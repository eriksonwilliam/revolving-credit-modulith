package com.eriksonwilliam.revolvingcredit.payment.infrastructure;

import com.eriksonwilliam.revolvingcredit.payment.application.PayableInvoiceRepository;
import com.eriksonwilliam.revolvingcredit.payment.domain.PayableInvoice;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Adapter PostgreSQL da porta {@link PayableInvoiceRepository}, com SQL parametrizado.
 *
 * <p>Valor devido e valor pago compartilham a coluna {@code currency}.
 */
class JdbcPayableInvoiceRepository implements PayableInvoiceRepository {

    private static final String SELECT_BY_ID = """
            select invoice_id, customer_id, cycle_end, currency, amount_due, purchase_count, closed_at,
                   registered_at, amount_paid
            from payable_invoice
            where invoice_id = :invoiceId
            """;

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
                     registered_at, amount_paid)
                values
                    (:invoiceId, :customerId, :cycleEnd, :currency, :amountDue, :purchaseCount, :closedAt,
                     :registeredAt, :amountPaid)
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
                .param("amountPaid", invoice.amountPaid().amount())
                .update();
        return inserted == 1;
    }

    @Override
    public Optional<PayableInvoice> lockById(UUID invoiceId) {
        return jdbc.sql(SELECT_BY_ID + "for update")
                .param("invoiceId", invoiceId)
                .query(JdbcPayableInvoiceRepository::toInvoice)
                .optional();
    }

    @Override
    public Optional<PayableInvoice> findById(UUID invoiceId) {
        return jdbc.sql(SELECT_BY_ID)
                .param("invoiceId", invoiceId)
                .query(JdbcPayableInvoiceRepository::toInvoice)
                .optional();
    }

    @Override
    public void update(PayableInvoice invoice) {
        jdbc.sql("update payable_invoice set amount_paid = :amountPaid where invoice_id = :invoiceId")
                .param("invoiceId", invoice.invoiceId())
                .param("amountPaid", invoice.amountPaid().amount())
                .update();
    }

    static PayableInvoice toInvoice(ResultSet row, int rowNumber) throws SQLException {
        var currency = row.getString("currency");
        return PayableInvoice.restore(
                row.getObject("invoice_id", UUID.class),
                row.getObject("customer_id", UUID.class),
                row.getTimestamp("cycle_end").toInstant(),
                Money.of(row.getBigDecimal("amount_due"), currency),
                row.getInt("purchase_count"),
                row.getTimestamp("closed_at").toInstant(),
                row.getTimestamp("registered_at").toInstant(),
                Money.of(row.getBigDecimal("amount_paid"), currency));
    }
}
