package com.eriksonwilliam.revolvingcredit.purchase.infrastructure;

import com.eriksonwilliam.revolvingcredit.purchase.application.PurchaseRepository;
import com.eriksonwilliam.revolvingcredit.purchase.domain.Purchase;
import java.sql.Timestamp;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Adapter PostgreSQL da porta {@link PurchaseRepository}, com SQL parametrizado. */
class JdbcPurchaseRepository implements PurchaseRepository {

    private final JdbcClient jdbc;

    JdbcPurchaseRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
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
