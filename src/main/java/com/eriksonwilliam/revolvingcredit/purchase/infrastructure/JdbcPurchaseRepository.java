package com.eriksonwilliam.revolvingcredit.purchase.infrastructure;

import com.eriksonwilliam.revolvingcredit.purchase.application.PurchaseRepository;
import com.eriksonwilliam.revolvingcredit.purchase.domain.Purchase;
import com.eriksonwilliam.revolvingcredit.purchase.domain.PurchaseId;
import com.eriksonwilliam.revolvingcredit.purchase.domain.PurchaseStatus;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.sql.Timestamp;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Adapter PostgreSQL da porta {@link PurchaseRepository}, com SQL parametrizado. */
class JdbcPurchaseRepository implements PurchaseRepository {

    private final JdbcClient jdbc;

    JdbcPurchaseRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean claimKey(String ownerSubject, UUID idempotencyKey, Purchase purchase) {
        int inserted = jdbc.sql("""
                insert into purchase_idempotency (owner_subject, idempotency_key, purchase_id)
                values (:ownerSubject, :idempotencyKey, :purchaseId)
                on conflict (owner_subject, idempotency_key) do nothing
                """)
                .param("ownerSubject", ownerSubject)
                .param("idempotencyKey", idempotencyKey)
                .param("purchaseId", purchase.id().value())
                .update();
        return inserted == 1;
    }

    @Override
    public Optional<Purchase> findByKey(String ownerSubject, UUID idempotencyKey) {
        return jdbc.sql("""
                select p.id, p.customer_id, p.amount, p.currency, p.status, p.authorized_at
                from purchase_idempotency i
                join purchase p on p.id = i.purchase_id
                where i.owner_subject = :ownerSubject
                  and i.idempotency_key = :idempotencyKey
                """)
                .param("ownerSubject", ownerSubject)
                .param("idempotencyKey", idempotencyKey)
                .query((row, rowNumber) -> Purchase.restore(
                        new PurchaseId(row.getObject("id", UUID.class)),
                        row.getObject("customer_id", UUID.class),
                        Money.of(row.getBigDecimal("amount"), row.getString("currency")),
                        PurchaseStatus.valueOf(row.getString("status")),
                        row.getTimestamp("authorized_at").toInstant()))
                .optional();
    }

    @Override
    public void add(Purchase purchase) {
        jdbc.sql("""
                insert into purchase (id, customer_id, amount, currency, status, authorized_at)
                values (:id, :customerId, :amount, :currency, :status, :authorizedAt)
                """)
                .param("id", purchase.id().value())
                .param("customerId", purchase.customerId())
                .param("amount", purchase.amount().amount())
                .param("currency", purchase.amount().currencyCode())
                .param("status", purchase.status().name())
                .param("authorizedAt", Timestamp.from(purchase.authorizedAt()))
                .update();
    }
}
