package com.eriksonwilliam.revolvingcredit.payment.infrastructure;

import com.eriksonwilliam.revolvingcredit.payment.application.InvoicePaymentRepository;
import com.eriksonwilliam.revolvingcredit.payment.domain.InvoicePayment;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.sql.Timestamp;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Adapter PostgreSQL da porta {@link InvoicePaymentRepository}, com SQL parametrizado. */
class JdbcInvoicePaymentRepository implements InvoicePaymentRepository {

    private final JdbcClient jdbc;

    JdbcInvoicePaymentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean claimKey(InvoicePayment payment) {
        // Um pagamento concorrente com a mesma chave ainda não confirmado faz este
        // insert esperar; depois do commit dele, o conflito devolve zero linhas.
        int inserted = jdbc.sql("""
                insert into invoice_payment (id, idempotency_key, invoice_id, amount, currency, paid_at)
                values (:id, :key, :invoiceId, :amount, :currency, :paidAt)
                on conflict (idempotency_key) do nothing
                """)
                .param("id", payment.id())
                .param("key", payment.idempotencyKey())
                .param("invoiceId", payment.invoiceId())
                .param("amount", payment.amount().amount())
                .param("currency", payment.amount().currencyCode())
                .param("paidAt", Timestamp.from(payment.paidAt()))
                .update();
        return inserted == 1;
    }

    @Override
    public Optional<InvoicePayment> findByKey(UUID idempotencyKey) {
        return jdbc.sql("""
                select id, idempotency_key, invoice_id, amount, currency, paid_at
                from invoice_payment
                where idempotency_key = :key
                """)
                .param("key", idempotencyKey)
                .query((row, rowNumber) -> new InvoicePayment(
                        row.getObject("id", UUID.class),
                        row.getObject("idempotency_key", UUID.class),
                        row.getObject("invoice_id", UUID.class),
                        Money.of(row.getBigDecimal("amount"), row.getString("currency")),
                        row.getTimestamp("paid_at").toInstant()))
                .optional();
    }
}
