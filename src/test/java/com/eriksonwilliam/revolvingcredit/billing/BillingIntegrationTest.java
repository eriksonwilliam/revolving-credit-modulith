package com.eriksonwilliam.revolvingcredit.billing;

import com.eriksonwilliam.revolvingcredit.billing.application.CloseInvoice;
import com.eriksonwilliam.revolvingcredit.purchase.PurchaseIntegrationTest;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

/**
 * Base dos testes de integração do billing: a mesma jornada real do purchase
 * (cadastro → aprovação → conta → compras), mais um consumidor simulado de
 * {@link InvoiceClosed} para observar o registro de publicação.
 */
@Import(BillingTestConfiguration.class)
abstract class BillingIntegrationTest extends PurchaseIntegrationTest {

    protected static final String DO_FECHAMENTO = "event_type = '" + InvoiceClosed.class.getName() + "'"
            + " and listener_id like '%InvoiceClosedProbe%'";

    @Autowired
    protected CloseInvoice closeInvoice;

    @Autowired
    protected InvoiceClosedProbe invoiceClosedConsumer;

    @BeforeEach
    void limparConsumidor() {
        invoiceClosedConsumer.reset();
    }

    /** Instante já passado, na precisão do banco, com a garantia de que o relógio andou depois dele. */
    protected static Instant corteAgora() {
        var corte = Instant.now().truncatedTo(ChronoUnit.MICROS);
        while (!Instant.now().truncatedTo(ChronoUnit.MICROS).isAfter(corte)) {
            Thread.onSpinWait();
        }
        return corte;
    }

    protected long faturas(UUID cliente) {
        return count("select count(*) from invoice where customer_id = '" + cliente + "'");
    }

    protected List<UUID> comprasNaFatura(UUID fatura) {
        return jdbc.sql("select purchase_id from invoice_line where invoice_id = :fatura order by purchased_at")
                .param("fatura", fatura).query(UUID.class).list();
    }

    protected BigDecimal valor(UUID cliente, String coluna) {
        return (BigDecimal) conta(cliente).get(coluna);
    }
}
