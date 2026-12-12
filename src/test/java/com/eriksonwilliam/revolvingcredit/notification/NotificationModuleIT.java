package com.eriksonwilliam.revolvingcredit.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.eriksonwilliam.revolvingcredit.TestcontainersConfiguration;
import com.eriksonwilliam.revolvingcredit.billing.InvoiceClosed;
import com.eriksonwilliam.revolvingcredit.billing.application.CloseInvoice;
import com.eriksonwilliam.revolvingcredit.creditline.CreditLimitApproved;
import com.eriksonwilliam.revolvingcredit.creditline.application.ApproveCreditLimit;
import com.eriksonwilliam.revolvingcredit.payment.PaymentApplied;
import com.eriksonwilliam.revolvingcredit.payment.application.PayInvoice;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.ActiveProfiles;

/**
 * Teste de módulo: sobe só o {@code notification} (modo standalone), sem beans
 * de nenhum outro módulo. Os eventos são publicados diretamente, como fariam os
 * módulos donos.
 */
@ApplicationModuleTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class NotificationModuleIT {

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private ApplicationContext context;

    private static Instant agora() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    private static Money brl(String valor) {
        return Money.of(new BigDecimal(valor), "BRL");
    }

    private Map<String, Object> notificacao(String tipo, UUID origem) {
        return jdbc.sql("""
                        select customer_id, event_version, occurred_at, recorded_at
                        from notification where kind = :tipo and source_id = :origem""")
                .param("tipo", tipo).param("origem", origem)
                .query().listOfRows().stream().findFirst().orElse(null);
    }

    private long notificacoes(UUID origem) {
        return jdbc.sql("select count(*) from notification where source_id = :origem")
                .param("origem", origem).query(Long.class).single();
    }

    private String concluidas(UUID origem, long esperadas) {
        var status = jdbc.sql("select status from event_publication where serialized_event like :id")
                .param("id", "%" + origem + "%").query(String.class).list();
        return status.size() == esperadas && status.stream().allMatch("COMPLETED"::equals)
                ? String.join(",", status) : null;
    }

    @Test
    void sobeSemBeansDeOutrosModulos() {
        assertThat(context.getBeanNamesForType(ApproveCreditLimit.class)).isEmpty();
        assertThat(context.getBeanNamesForType(CloseInvoice.class)).isEmpty();
        assertThat(context.getBeanNamesForType(PayInvoice.class)).isEmpty();
    }

    @Test
    void limiteAprovadoGeraNotificacao(Scenario scenario) {
        var evento = new CreditLimitApproved(UUID.randomUUID(), UUID.randomUUID(), brl("1000"), agora());

        scenario.publish(evento)
                .andWaitForStateChange(() -> notificacao("CREDIT_LIMIT_APPROVED", evento.creditLineId()))
                .andVerify(registro -> {
                    assertThat(registro.get("customer_id")).isEqualTo(evento.customerId());
                    assertThat(registro.get("event_version")).isEqualTo(1);
                    assertThat(((Timestamp) registro.get("occurred_at")).toInstant()).isEqualTo(evento.occurredAt());
                    assertThat(((Timestamp) registro.get("recorded_at")).toInstant())
                            .isAfterOrEqualTo(evento.occurredAt());
                });
    }

    @Test
    void faturaFechadaGeraNotificacao(Scenario scenario) {
        var corte = agora();
        var evento = new InvoiceClosed(UUID.randomUUID(), UUID.randomUUID(), corte, brl("400"), 2,
                corte.plusSeconds(1));

        scenario.publish(evento)
                .andWaitForStateChange(() -> notificacao("INVOICE_CLOSED", evento.invoiceId()))
                .andVerify(registro -> assertThat(registro.get("customer_id")).isEqualTo(evento.customerId()));
    }

    @Test
    void pagamentoAplicadoGeraNotificacao(Scenario scenario) {
        var evento = new PaymentApplied(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), brl("150"),
                brl("250"), false, agora());

        scenario.publish(evento)
                .andWaitForStateChange(() -> notificacao("PAYMENT_APPLIED", evento.paymentId()))
                .andVerify(registro -> assertThat(registro.get("customer_id")).isEqualTo(evento.customerId()));
    }

    @Test
    void reentregaDoMesmoEventoNaoDuplicaNemAltera(Scenario scenario) {
        var evento = new PaymentApplied(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), brl("150"),
                brl("0"), true, agora());

        scenario.publish(evento).andWaitForStateChange(() -> concluidas(evento.paymentId(), 1));
        var primeiro = notificacao("PAYMENT_APPLIED", evento.paymentId());

        scenario.publish(evento)
                .andWaitForStateChange(() -> concluidas(evento.paymentId(), 2))
                .andVerify(status -> {
                    assertThat(notificacoes(evento.paymentId())).isEqualTo(1);
                    assertThat(notificacao("PAYMENT_APPLIED", evento.paymentId())).isEqualTo(primeiro);
                });
    }
}
