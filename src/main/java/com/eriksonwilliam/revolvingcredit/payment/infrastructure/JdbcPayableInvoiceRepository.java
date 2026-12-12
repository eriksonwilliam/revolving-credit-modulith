package com.eriksonwilliam.revolvingcredit.payment.infrastructure;

import com.eriksonwilliam.revolvingcredit.payment.application.PayableInvoiceRepository;
import com.eriksonwilliam.revolvingcredit.payment.domain.PayableInvoice;
import java.sql.Timestamp;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Adapter PostgreSQL da porta {@link PayableInvoiceRepository}, com SQL parametrizado. */
class JdbcPayableInvoiceRepository implements PayableInvoiceRepository {

    private final JdbcClient jdbc;

    JdbcPayableInvoiceRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean addIfAbsent(PayableInvoice invoice) {
        // DO NOTHING, nunca DO UPDATE: a reentrega não altera o valor já gravado.
        int inserted = jdbc.sql("""
                insert into payable_invoice
                    (invoice_id, customer_id, cycle_end, currency, amount_due, purchase_count, closed_at,
                     registered_at)
                values
                    (:invoiceId, :customerId, :cycleEnd, :currency, :amountDue, :purchaseCount, :closedAt,
                     :registeredAt)
                on conflict (invoice_id) do nothing
                """)
                .param("invoiceId", invoice.invoiceId())
                .param("customerId", invoice.customerId())
                .param("cycleEnd", Timestamp.from(invoice.cycleEnd()))
                .param("currency", invoice.amountDue().currencyCode())
                .param("amountDue", invoice.amountDue().amount())
                .param("purchaseCount", invoice.purchaseCount())
                .param("closedAt", Timestamp.from(invoice.closedAt()))
                .param("registeredAt", Timestamp.from(invoice.registeredAt()))
                .update();
        return inserted == 1;
    }
}
