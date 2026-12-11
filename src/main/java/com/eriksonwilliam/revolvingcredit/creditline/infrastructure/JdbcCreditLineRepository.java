package com.eriksonwilliam.revolvingcredit.creditline.infrastructure;

import com.eriksonwilliam.revolvingcredit.creditline.application.ConcurrentCreditLineUpdateException;
import com.eriksonwilliam.revolvingcredit.creditline.application.CreditLineRepository;
import com.eriksonwilliam.revolvingcredit.creditline.domain.CreditLine;
import com.eriksonwilliam.revolvingcredit.creditline.domain.CreditLineId;
import com.eriksonwilliam.revolvingcredit.creditline.domain.CreditLineStatus;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Adapter PostgreSQL da porta {@link CreditLineRepository}, com SQL parametrizado.
 *
 * <p>Idempotência da abertura por {@code ON CONFLICT (customer_id) DO NOTHING}:
 * duas entregas simultâneas do mesmo evento gravam uma única linha sem erro.
 * Concorrência na aprovação por versão: {@code UPDATE ... WHERE version = :lida}.
 */
class JdbcCreditLineRepository implements CreditLineRepository {

    private final JdbcClient jdbc;

    JdbcCreditLineRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean addIfAbsent(CreditLine creditLine) {
        int inserted = jdbc.sql("""
                insert into credit_line
                    (id, customer_id, status, approved_limit_amount, approved_limit_currency,
                     created_at, updated_at, approved_at, version)
                values
                    (:id, :customerId, :status, :amount, :currency, :createdAt, :updatedAt, :approvedAt, :version)
                on conflict (customer_id) do nothing
                """)
                .param("id", creditLine.id().value())
                .param("customerId", creditLine.customerId())
                .params(changes(creditLine))
                .param("createdAt", Timestamp.from(creditLine.createdAt()))
                .param("version", creditLine.version())
                .update();
        return inserted == 1;
    }

    @Override
    public Optional<CreditLine> findByCustomerId(UUID customerId) {
        return jdbc.sql("""
                select id, customer_id, status, approved_limit_amount, approved_limit_currency,
                       created_at, updated_at, approved_at, version
                from credit_line
                where customer_id = :customerId
                """)
                .param("customerId", customerId)
                .query(JdbcCreditLineRepository::toCreditLine)
                .optional();
    }

    @Override
    public void update(CreditLine creditLine) {
        int updated = jdbc.sql("""
                update credit_line
                set status = :status,
                    approved_limit_amount = :amount,
                    approved_limit_currency = :currency,
                    updated_at = :updatedAt,
                    approved_at = :approvedAt,
                    version = version + 1
                where id = :id and version = :version
                """)
                .param("id", creditLine.id().value())
                .params(changes(creditLine))
                .param("version", creditLine.version())
                .update();
        if (updated == 0) {
            throw new ConcurrentCreditLineUpdateException(creditLine.id().value());
        }
    }

    /** Colunas que mudam com o ciclo de vida da linha, comuns a insert e update. */
    private static Map<String, Object> changes(CreditLine creditLine) {
        var limit = creditLine.approvedLimit();
        var values = new HashMap<String, Object>();
        values.put("status", creditLine.status().name());
        values.put("amount", limit.map(Money::amount).orElse(null));
        values.put("currency", limit.map(Money::currencyCode).orElse(null));
        values.put("updatedAt", Timestamp.from(creditLine.updatedAt()));
        values.put("approvedAt", creditLine.approvedAt().map(Timestamp::from).orElse(null));
        return values;
    }

    private static CreditLine toCreditLine(ResultSet row, int rowNumber) throws SQLException {
        BigDecimal amount = row.getBigDecimal("approved_limit_amount");
        Money limit = amount == null ? null : Money.of(amount, row.getString("approved_limit_currency"));
        Timestamp approvedAt = row.getTimestamp("approved_at");
        return CreditLine.restore(
                new CreditLineId(row.getObject("id", UUID.class)),
                row.getObject("customer_id", UUID.class),
                CreditLineStatus.valueOf(row.getString("status")),
                limit,
                row.getTimestamp("created_at").toInstant(),
                row.getTimestamp("updated_at").toInstant(),
                approvedAt == null ? null : approvedAt.toInstant(),
                row.getLong("version"));
    }
}
