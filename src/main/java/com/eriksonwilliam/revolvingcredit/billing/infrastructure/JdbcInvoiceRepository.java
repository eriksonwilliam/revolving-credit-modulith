package com.eriksonwilliam.revolvingcredit.billing.infrastructure;

import com.eriksonwilliam.revolvingcredit.billing.application.InvoiceRepository;
import com.eriksonwilliam.revolvingcredit.billing.domain.Invoice;
import com.eriksonwilliam.revolvingcredit.billing.domain.InvoiceId;
import com.eriksonwilliam.revolvingcredit.billing.domain.InvoiceLine;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Adapter PostgreSQL da porta {@link InvoiceRepository}, com SQL parametrizado.
 *
 * <p>O cabeçalho é gravado em dois passos na mesma transação: {@link #claimCycle}
 * insere a chave do ciclo antes de faturar a conta, e {@link #complete} grava
 * total e compras. Nenhuma transação confirmada deixa o cabeçalho sem total.
 */
class JdbcInvoiceRepository implements InvoiceRepository {

    private final JdbcClient jdbc;

    JdbcInvoiceRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean claimCycle(InvoiceId id, UUID customerId, Instant cycleEnd, Instant closedAt) {
        // Um fechamento concorrente do mesmo ciclo ainda não confirmado faz este
        // insert esperar; depois do commit dele, o conflito devolve zero linhas.
        int inserted = jdbc.sql("""
                insert into invoice (id, customer_id, cycle_end, closed_at)
                values (:id, :customerId, :cycleEnd, :closedAt)
                on conflict (customer_id, cycle_end) do nothing
                """)
                .param("id", id.value())
                .param("customerId", customerId)
                .param("cycleEnd", Timestamp.from(cycleEnd))
                .param("closedAt", Timestamp.from(closedAt))
                .update();
        return inserted == 1;
    }

    @Override
    public void complete(Invoice invoice) {
        jdbc.sql("""
                update invoice
                set currency = :currency, total = :total, purchase_count = :purchaseCount
                where id = :id
                """)
                .param("id", invoice.id().value())
                .param("currency", invoice.total().currencyCode())
                .param("total", invoice.total().amount())
                .param("purchaseCount", invoice.purchaseCount())
                .update();
        for (var line : invoice.lines()) {
            jdbc.sql("""
                    insert into invoice_line (invoice_id, purchase_id, amount, currency, purchased_at)
                    values (:invoiceId, :purchaseId, :amount, :currency, :purchasedAt)
                    """)
                    .param("invoiceId", invoice.id().value())
                    .param("purchaseId", line.purchaseId())
                    .param("amount", line.amount().amount())
                    .param("currency", line.amount().currencyCode())
                    .param("purchasedAt", Timestamp.from(line.purchasedAt()))
                    .update();
        }
    }

    @Override
    public Optional<Invoice> findByCycle(UUID customerId, Instant cycleEnd) {
        return jdbc.sql("""
                select id, currency, closed_at
                from invoice
                where customer_id = :customerId and cycle_end = :cycleEnd
                """)
                .param("customerId", customerId)
                .param("cycleEnd", Timestamp.from(cycleEnd))
                .query((row, rowNumber) -> new Header(
                        new InvoiceId(row.getObject("id", UUID.class)),
                        Currency.getInstance(row.getString("currency")),
                        row.getTimestamp("closed_at").toInstant()))
                .optional()
                .map(header -> Invoice.restore(header.id(), customerId, cycleEnd, header.currency(),
                        lines(header.id()), header.closedAt()));
    }

    private List<InvoiceLine> lines(InvoiceId id) {
        return jdbc.sql("""
                select purchase_id, amount, currency, purchased_at
                from invoice_line
                where invoice_id = :invoiceId
                order by purchased_at, purchase_id
                """)
                .param("invoiceId", id.value())
                .query((row, rowNumber) -> new InvoiceLine(
                        row.getObject("purchase_id", UUID.class),
                        Money.of(row.getBigDecimal("amount"), row.getString("currency")),
                        row.getTimestamp("purchased_at").toInstant()))
                .list();
    }

    private record Header(InvoiceId id, Currency currency, Instant closedAt) {
    }
}
