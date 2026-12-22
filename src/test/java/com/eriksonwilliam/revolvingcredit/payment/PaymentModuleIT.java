package com.eriksonwilliam.revolvingcredit.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.OwnerAuthorizationTestConfiguration;
import com.eriksonwilliam.revolvingcredit.TestcontainersConfiguration;
import com.eriksonwilliam.revolvingcredit.account.AccountPayments;
import com.eriksonwilliam.revolvingcredit.billing.InvoiceClosed;
import com.eriksonwilliam.revolvingcredit.billing.application.CloseInvoice;
import com.eriksonwilliam.revolvingcredit.payment.application.RegisterPayableInvoice;
import com.eriksonwilliam.revolvingcredit.payment.application.RegisterPayableInvoiceCommand;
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
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.exc.InvalidFormatException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Teste de módulo: sobe só o {@code payment} (modo standalone), sem beans do
 * {@code billing} nem do {@code account}. Os testes exercitam o caso de uso;
 * o adapter Kafka é coberto pelos testes de integração ponta a ponta.
 */
@ApplicationModuleTest
@Import({TestcontainersConfiguration.class, PaymentModuleIT.AccountStub.class,
    OwnerAuthorizationTestConfiguration.class})
@ActiveProfiles("test")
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
    private RegisterPayableInvoice registerPayableInvoice;

    private static RegisterPayableInvoiceCommand fechamento(String total, int versao) {
        var corte = Instant.now().truncatedTo(ChronoUnit.MICROS);
        return new RegisterPayableInvoiceCommand(UUID.randomUUID(), UUID.randomUUID(), corte,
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

    private String recusa(UUID fatura) {
        return jdbc.sql("select reason from payment_rejected_event where event_type = 'InvoiceClosed' "
                        + "and source_id = :fatura")
                .param("fatura", fatura).query(String.class).optional().orElse(null);
    }

    @Test
    void sobeSemOsBeansDoBilling() {
        assertThat(context.getBeanNamesForType(CloseInvoice.class)).isEmpty();
    }

    @Test
    void registraAFaturaAPagar() {
        var evento = fechamento("400.00", 1);

        assertThat(registerPayableInvoice.execute(evento))
                .isEqualTo(RegisterPayableInvoice.Outcome.REGISTERED);
        var registro = aPagar(evento.invoiceId());
        assertThat(registro.get("customer_id")).isEqualTo(evento.customerId());
        assertThat(((Timestamp) registro.get("cycle_end")).toInstant()).isEqualTo(evento.cycleEnd());
        assertThat(registro.get("currency")).isEqualTo("BRL");
        assertThat(registro.get("amount_due")).isEqualTo(new BigDecimal("400.00"));
        assertThat(registro.get("purchase_count")).isEqualTo(2);
        assertThat(((Timestamp) registro.get("closed_at")).toInstant()).isEqualTo(evento.closedAt());
    }

    @Test
    void reentregaNaoDuplicaNemAlteraAFaturaAPagar() {
        var evento = fechamento("400.00", 1);
        var duplicado = new RegisterPayableInvoiceCommand(evento.invoiceId(), evento.customerId(), evento.cycleEnd(),
                Money.of(new BigDecimal("999.99"), "BRL"), 9, evento.closedAt(), 1);

        assertThat(registerPayableInvoice.execute(evento))
                .isEqualTo(RegisterPayableInvoice.Outcome.REGISTERED);
        assertThat(registerPayableInvoice.execute(duplicado))
                .isEqualTo(RegisterPayableInvoice.Outcome.ALREADY_REGISTERED);

        assertThat(registros(evento.invoiceId())).isEqualTo(1);
        assertThat(aPagar(evento.invoiceId()).get("amount_due")).isEqualTo(new BigDecimal("400.00"));
        assertThat(aPagar(evento.invoiceId()).get("purchase_count")).isEqualTo(2);
    }

    @Test
    void versaoDesconhecidaNaoGravaAFaturaERegistraARecusa() {
        var evento = fechamento("400.00", 2);

        assertThat(registerPayableInvoice.execute(evento)).isEqualTo(RegisterPayableInvoice.Outcome.REJECTED);
        assertThat(registros(evento.invoiceId())).isZero();
        assertThat(recusa(evento.invoiceId())).contains("Versão de evento não suportada: 2");
    }

    @Test
    void totalNegativoNaoGravaAFaturaERegistraARecusa() {
        var evento = fechamento("-0.01", 1);

        assertThat(registerPayableInvoice.execute(evento)).isEqualTo(RegisterPayableInvoice.Outcome.REJECTED);
        assertThat(registros(evento.invoiceId())).isZero();
        assertThat(recusa(evento.invoiceId())).contains("amountDue");
    }

    @Test
    void reentregaDeEventoInvalidoNaoDuplicaARecusa() {
        var evento = fechamento("400.00", 2);

        assertThat(registerPayableInvoice.execute(evento)).isEqualTo(RegisterPayableInvoice.Outcome.REJECTED);
        assertThat(registerPayableInvoice.execute(evento)).isEqualTo(RegisterPayableInvoice.Outcome.REJECTED);
        assertThat(jdbc.sql("select count(*) from payment_rejected_event where source_id = :fatura")
                .param("fatura", evento.invoiceId()).query(Long.class).single()).isEqualTo(1);
    }

    /**
     * Moeda fora da ISO 4217 não chega ao consumidor: {@link Money} usa
     * {@code java.util.Currency}, e o evento serializado no registro não
     * desserializa.
     */
    @Test
    void moedaForaDaIso4217NaoDesserializa() {
        var command = fechamento("10", 1);
        var evento = new InvoiceClosed(command.invoiceId(), command.customerId(), command.cycleEnd(), command.total(),
                command.purchaseCount(), command.closedAt(), command.eventVersion());
        var serializado = json.writeValueAsString(evento);
        assertThat(serializado).contains("\"BRL\"");

        assertThatThrownBy(() -> json.readValue(serializado.replace("\"BRL\"", "\"ZZZ\""), InvoiceClosed.class))
                .isInstanceOf(InvalidFormatException.class)
                .hasMessageContaining("Unrecognized currency");
        assertThatThrownBy(() -> Money.of(BigDecimal.ONE, "ZZZ")).isInstanceOf(InvalidMoneyException.class);
    }
}
