package com.eriksonwilliam.revolvingcredit.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.OwnerAuthorizationTestConfiguration;
import com.eriksonwilliam.revolvingcredit.TestcontainersConfiguration;
import com.eriksonwilliam.revolvingcredit.account.AccountPayments;
import com.eriksonwilliam.revolvingcredit.billing.InvoiceClosed;
import com.eriksonwilliam.revolvingcredit.billing.application.CloseInvoice;
import com.eriksonwilliam.revolvingcredit.shared.InvalidMoneyException;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.exc.InvalidFormatException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Teste de módulo: sobe só o {@code payment} (modo standalone), sem beans do
 * {@code billing} nem do {@code account}. {@link InvoiceClosed} é publicado
 * diretamente, como faria o módulo dono; a porta {@link AccountPayments} é
 * substituída por um dublê, porque estes testes não pagam.
 */
@ApplicationModuleTest
@Import({TestcontainersConfiguration.class, PaymentModuleIT.AccountStub.class,
    OwnerAuthorizationTestConfiguration.class})
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class PaymentModuleIT {

    @TestConfiguration(proxyBeanMethods = false)
    static class AccountStub {

        @Bean
        AccountPayments accountPayments() {
            return payment -> {
                throw new UnsupportedOperationException("o teste de módulo não paga");
            };
        }
    }

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private JsonMapper json;

    @Autowired
    private MeterRegistry meters;

    private double recusasContadas() {
        return meters.get("credit.events.rejected").tag("event_type", "InvoiceClosed").counter().count();
    }

    private static InvoiceClosed fechamento(String total, int versao) {
        var corte = Instant.now().truncatedTo(ChronoUnit.MICROS);
        return new InvoiceClosed(UUID.randomUUID(), UUID.randomUUID(), corte,
                Money.of(new BigDecimal(total), "BRL"), 2, corte.plusSeconds(1), versao);
    }

    private Map<String, Object> aPagar(UUID fatura) {
        return jdbc.sql("""
                        select customer_id, cycle_end, currency, amount_due, purchase_count, closed_at
                        from payable_invoice where invoice_id = :fatura""")
                .param("fatura", fatura)
                .query().listOfRows().stream().findFirst().orElse(null);
    }

    private long registros(UUID fatura) {
        return jdbc.sql("select count(*) from payable_invoice where invoice_id = :fatura")
                .param("fatura", fatura).query(Long.class).single();
    }

    private String statusDasPublicacoes(UUID fatura, long esperadas) {
        var status = jdbc.sql("select status from event_publication where serialized_event like :id")
                .param("id", "%" + fatura + "%").query(String.class).list();
        return status.size() == esperadas && !status.contains("PUBLISHED") && !status.contains("PROCESSING")
                ? String.join(",", status) : null;
    }

    @Test
    void sobeSemOsBeansDoBilling() {
        assertThat(context.getBeanNamesForType(CloseInvoice.class)).isEmpty();
    }

    @Test
    void invoiceClosedRegistraAFaturaAPagar(Scenario scenario) {
        var evento = fechamento("400.00", 1);
        var antes = recusasContadas();

        scenario.publish(evento)
                .andWaitForStateChange(() -> aPagar(evento.invoiceId()))
                .andVerify(registro -> {
                    assertThat(registro.get("customer_id")).isEqualTo(evento.customerId());
                    assertThat(((Timestamp) registro.get("cycle_end")).toInstant()).isEqualTo(evento.cycleEnd());
                    assertThat(registro.get("currency")).isEqualTo("BRL");
                    assertThat(registro.get("amount_due")).isEqualTo(new BigDecimal("400.00"));
                    assertThat(registro.get("purchase_count")).isEqualTo(2);
                    assertThat(((Timestamp) registro.get("closed_at")).toInstant()).isEqualTo(evento.occurredAt());
                });
        assertThat(recusasContadas()).isEqualTo(antes);
    }

    @Test
    void faturaVaziaEhRegistradaComZero(Scenario scenario) {
        var evento = fechamento("0", 1);

        scenario.publish(evento)
                .andWaitForStateChange(() -> aPagar(evento.invoiceId()))
                .andVerify(registro -> assertThat(registro.get("amount_due")).isEqualTo(new BigDecimal("0.00")));
    }

    @Test
    void reentregaDoMesmoEventoNaoDuplicaNemAlteraOValor(Scenario scenario) {
        var evento = fechamento("400.00", 1);
        var mesmaFaturaOutroValor = new InvoiceClosed(evento.invoiceId(), evento.customerId(), evento.cycleEnd(),
                Money.of(new BigDecimal("999.99"), "BRL"), 9, evento.occurredAt(), 1);

        scenario.publish(evento).andWaitForStateChange(() -> aPagar(evento.invoiceId()));
        scenario.publish(evento).andWaitForStateChange(() -> statusDasPublicacoes(evento.invoiceId(), 2));
        scenario.publish(mesmaFaturaOutroValor)
                .andWaitForStateChange(() -> statusDasPublicacoes(evento.invoiceId(), 3))
                .andVerify(status -> assertThat(status).isEqualTo("COMPLETED,COMPLETED,COMPLETED"));

        assertThat(registros(evento.invoiceId())).isEqualTo(1);
        assertThat(aPagar(evento.invoiceId()).get("amount_due")).isEqualTo(new BigDecimal("400.00"));
        assertThat(aPagar(evento.invoiceId()).get("purchase_count")).isEqualTo(2);
    }

    private String recusa(UUID fatura) {
        return jdbc.sql("select reason from payment_rejected_event where event_type = 'InvoiceClosed' "
                        + "and source_id = :fatura")
                .param("fatura", fatura).query(String.class).optional().orElse(null);
    }

    @Test
    void versaoDesconhecidaNaoGravaAFaturaRegistraARecusaEConcluiAPublicacao(Scenario scenario) {
        var evento = fechamento("400.00", 2);

        scenario.publish(evento)
                .andWaitForStateChange(() -> statusDasPublicacoes(evento.invoiceId(), 1))
                .andVerify(status -> assertThat(status).isEqualTo("COMPLETED"));

        assertThat(registros(evento.invoiceId())).isZero();
        assertThat(recusa(evento.invoiceId())).contains("Versão de evento não suportada: 2");
    }

    @Test
    void totalNegativoNaoGravaAFaturaRegistraARecusaEConcluiAPublicacao(Scenario scenario) {
        var evento = fechamento("-0.01", 1);

        scenario.publish(evento)
                .andWaitForStateChange(() -> statusDasPublicacoes(evento.invoiceId(), 1))
                .andVerify(status -> assertThat(status).isEqualTo("COMPLETED"));

        assertThat(registros(evento.invoiceId())).isZero();
        assertThat(recusa(evento.invoiceId())).contains("amountDue");
    }

    @Test
    void reentregaDeEventoInvalidoNaoDuplicaARecusa(Scenario scenario, CapturedOutput saida) {
        var evento = fechamento("400.00", 2);
        var antes = recusasContadas();

        scenario.publish(evento).andWaitForStateChange(() -> statusDasPublicacoes(evento.invoiceId(), 1));
        scenario.publish(evento)
                .andWaitForStateChange(() -> statusDasPublicacoes(evento.invoiceId(), 2))
                .andVerify(status -> assertThat(status).isEqualTo("COMPLETED,COMPLETED"));

        assertThat(jdbc.sql("select count(*) from payment_rejected_event where source_id = :fatura")
                .param("fatura", evento.invoiceId()).query(Long.class).single()).isEqualTo(1);
        // O registro de auditoria não duplica; o contador conta entregas, inclusive a reentrega.
        assertThat(recusasContadas()).isEqualTo(antes + 2);
        assertThat(meters.get("credit.events.rejected").counter().getId().getBaseUnit()).isEqualTo("events");
        assertThat(saida.getAll().lines().filter(linha -> linha.contains(evento.invoiceId().toString())))
                .hasSize(2).allSatisfy(linha -> assertThat(linha).contains(" WARN ")
                        .contains("Evento InvoiceClosed recusado e registrado para auditoria: invoiceId="
                                + evento.invoiceId() + ", version=2"));
    }

    /**
     * Moeda fora da ISO 4217 não chega ao consumidor: {@link Money} usa
     * {@code java.util.Currency}, e o evento serializado no registro não
     * desserializa.
     */
    @Test
    void moedaForaDaIso4217NaoDesserializa() {
        var serializado = json.writeValueAsString(fechamento("10", 1));
        assertThat(serializado).contains("\"BRL\"");

        assertThatThrownBy(() -> json.readValue(serializado.replace("\"BRL\"", "\"ZZZ\""), InvoiceClosed.class))
                .isInstanceOf(InvalidFormatException.class)
                .hasMessageContaining("Unrecognized currency");
        assertThatThrownBy(() -> Money.of(BigDecimal.ONE, "ZZZ")).isInstanceOf(InvalidMoneyException.class);
    }
}
