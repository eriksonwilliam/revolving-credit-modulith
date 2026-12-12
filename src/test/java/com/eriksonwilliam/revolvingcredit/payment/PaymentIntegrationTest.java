package com.eriksonwilliam.revolvingcredit.payment;

import static org.awaitility.Awaitility.await;

import com.eriksonwilliam.revolvingcredit.billing.application.CloseInvoice;
import com.eriksonwilliam.revolvingcredit.payment.application.PayInvoice;
import com.eriksonwilliam.revolvingcredit.payment.application.PayInvoiceCommand;
import com.eriksonwilliam.revolvingcredit.payment.application.PaymentResult;
import com.eriksonwilliam.revolvingcredit.purchase.PurchaseIntegrationTest;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

/**
 * Base dos testes de integração do pagamento: a jornada real até a fatura a
 * pagar (cadastro → limite → compras → fechamento → evento no payment), mais
 * um consumidor simulado de {@link PaymentApplied}.
 */
@Import(PaymentTestConfiguration.class)
abstract class PaymentIntegrationTest extends PurchaseIntegrationTest {

    protected static final String DO_PAGAMENTO = "event_type = '" + PaymentApplied.class.getName() + "'"
            + " and listener_id like '%PaymentAppliedProbe%'";

    @Autowired
    protected CloseInvoice closeInvoice;

    @Autowired
    protected PayInvoice payInvoice;

    @Autowired
    protected PaymentAppliedProbe paymentAppliedConsumer;

    @BeforeEach
    void limparConsumidor() {
        paymentAppliedConsumer.reset();
    }

    /** Instante já passado, na precisão do banco, com a garantia de que o relógio andou depois dele. */
    protected static Instant corteAgora() {
        var corte = Instant.now().truncatedTo(ChronoUnit.MICROS);
        while (!Instant.now().truncatedTo(ChronoUnit.MICROS).isAfter(corte)) {
            Thread.onSpinWait();
        }
        return corte;
    }

    /** Fecha o ciclo agora e espera a fatura a pagar chegar ao payment pelo evento. */
    protected UUID fecharEAguardarFaturaAPagar(UUID cliente) {
        var fatura = closeInvoice.execute(cliente, corteAgora()).id().value();
        await().atMost(ESPERA).until(() -> count(
                "select count(*) from payable_invoice where invoice_id = '" + fatura + "'") == 1);
        return fatura;
    }

    protected PaymentResult pagar(UUID chave, UUID fatura, String valor) {
        return payInvoice.execute(new PayInvoiceCommand(chave, fatura, new BigDecimal(valor), "BRL"));
    }

    protected BigDecimal valor(UUID cliente, String coluna) {
        return (BigDecimal) conta(cliente).get(coluna);
    }

    protected BigDecimal pagoNaFatura(UUID fatura) {
        return jdbc.sql("select amount_paid from payable_invoice where invoice_id = :fatura")
                .param("fatura", fatura).query(BigDecimal.class).single();
    }

    protected BigDecimal soma(String sql) {
        return jdbc.sql(sql).query(BigDecimal.class).single();
    }
}
