package com.eriksonwilliam.revolvingcredit.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.eriksonwilliam.revolvingcredit.billing.application.CloseInvoice;
import com.eriksonwilliam.revolvingcredit.payment.application.PayInvoice;
import com.eriksonwilliam.revolvingcredit.payment.application.PayInvoiceCommand;
import com.eriksonwilliam.revolvingcredit.purchase.PurchaseIntegrationTest;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Jornada real: cada fato publicado pelos outros módulos chega ao notification uma vez. */
class NotificationFlowIT extends PurchaseIntegrationTest {

    @Autowired
    private CloseInvoice closeInvoice;

    @Autowired
    private PayInvoice payInvoice;

    private List<String> tipos(UUID cliente) {
        return jdbc.sql("select kind from notification where customer_id = :cliente order by kind")
                .param("cliente", cliente).query(String.class).list();
    }

    @Test
    void aprovacaoFechamentoEPagamentoGeramUmaNotificacaoCada() {
        var cliente = clienteComLimite("1000.00");
        comprar(cliente, "400.00");
        var corte = Instant.now().truncatedTo(ChronoUnit.MICROS);
        await().atMost(ESPERA).until(() -> Instant.now().truncatedTo(ChronoUnit.MICROS).isAfter(corte));
        var fatura = closeInvoice.execute(cliente, corte).id().value();
        await().atMost(ESPERA).until(() -> count(
                "select count(*) from payable_invoice where invoice_id = '" + fatura + "'") == 1);

        var pagamento = payInvoice.execute(new PayInvoiceCommand(UUID.randomUUID(), fatura,
                new BigDecimal("400.00"), "BRL"));

        await().atMost(ESPERA).until(() -> tipos(cliente).size() == 3);
        assertThat(tipos(cliente)).containsExactly("CREDIT_LIMIT_APPROVED", "INVOICE_CLOSED", "PAYMENT_APPLIED");
        assertThat(count("select count(*) from notification where kind = 'INVOICE_CLOSED' and source_id = '"
                + fatura + "'")).isEqualTo(1);
        assertThat(count("select count(*) from notification where kind = 'PAYMENT_APPLIED' and source_id = '"
                + pagamento.paymentId() + "'")).isEqualTo(1);
    }
}
