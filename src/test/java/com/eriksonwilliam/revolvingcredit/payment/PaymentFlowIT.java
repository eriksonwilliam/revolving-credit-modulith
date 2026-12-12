package com.eriksonwilliam.revolvingcredit.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.eriksonwilliam.revolvingcredit.billing.application.CloseInvoice;
import com.eriksonwilliam.revolvingcredit.purchase.PurchaseIntegrationTest;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Jornada inteira: cadastro, limite, compras, fechamento e fatura a pagar registrada por evento. */
class PaymentFlowIT extends PurchaseIntegrationTest {

    private static final String DO_PAYMENT = "listener_id like '%InvoiceClosedListener%'";

    @Autowired
    private CloseInvoice closeInvoice;

    @Test
    void fechamentoDaFaturaRegistraAFaturaAPagarSemNenhumaRegraDePagamento() {
        var cliente = clienteComLimite("1000");
        comprar(cliente, "100");
        comprar(cliente, "250.50");
        var corte = Instant.now().truncatedTo(ChronoUnit.MICROS);
        await().atMost(ESPERA).until(() -> Instant.now().isAfter(corte));

        var fatura = closeInvoice.execute(cliente, corte);

        await().atMost(ESPERA).until(() -> count("select count(*) from event_publication where " + DO_PAYMENT
                + " and status = 'COMPLETED'") == 1);
        var registro = jdbc.sql("select amount_due, purchase_count from payable_invoice where invoice_id = :id")
                .param("id", fatura.id().value()).query().singleRow();
        assertThat(registro.get("amount_due")).isEqualTo(new BigDecimal("350.50"));
        assertThat(registro.get("purchase_count")).isEqualTo(2);
        // Registrar a fatura a pagar não baixa saldo nem libera limite.
        assertThat(conta(cliente).get("outstanding_balance")).isEqualTo(new BigDecimal("350.50"));
        assertThat(conta(cliente).get("available")).isEqualTo(new BigDecimal("649.50"));
    }

    @Test
    void fechamentoRepetidoNaoRegistraSegundaFaturaAPagar() {
        var cliente = clienteComLimite("1000");
        var corte = Instant.now().truncatedTo(ChronoUnit.MICROS);
        await().atMost(ESPERA).until(() -> Instant.now().isAfter(corte));

        closeInvoice.execute(cliente, corte);
        closeInvoice.execute(cliente, corte);

        await().atMost(ESPERA).until(() -> count("select count(*) from event_publication where " + DO_PAYMENT
                + " and status = 'COMPLETED'") == 1);
        assertThat(count("select count(*) from payable_invoice where customer_id = '" + cliente + "'"))
                .isEqualTo(1);
    }
}
