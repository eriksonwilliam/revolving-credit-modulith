package com.eriksonwilliam.revolvingcredit.account.infrastructure;

import com.eriksonwilliam.revolvingcredit.account.application.AccountRepository;
import com.eriksonwilliam.revolvingcredit.account.domain.Account;
import com.eriksonwilliam.revolvingcredit.account.domain.AccountId;
import com.eriksonwilliam.revolvingcredit.account.domain.AppliedPayment;
import com.eriksonwilliam.revolvingcredit.account.domain.Reservation;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Adapter PostgreSQL da porta {@link AccountRepository}, com SQL parametrizado.
 *
 * <p>Os três valores monetários da conta compartilham a coluna {@code currency}:
 * a invariante de moeda única do agregado vira estrutura da tabela.
 */
class JdbcAccountRepository implements AccountRepository {

    private static final String SELECT_BY_CUSTOMER = """
            select id, customer_id, credit_line_id, currency, total_limit, outstanding_balance,
                   reserved_amount, created_at, updated_at, last_billed_cycle_end
            from account
            where customer_id = :customerId
            """;

    private final JdbcClient jdbc;

    JdbcAccountRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean addIfAbsent(Account account) {
        // Sem alvo no ON CONFLICT: cobre as duas unicidades (linha de crédito e cliente).
        int inserted = jdbc.sql("""
                insert into account
                    (id, customer_id, credit_line_id, currency, total_limit, outstanding_balance, reserved_amount,
                     created_at, updated_at)
                values
                    (:id, :customerId, :creditLineId, :currency, :totalLimit, :balance, :reserved,
                     :createdAt, :updatedAt)
                on conflict do nothing
                """)
                .param("id", account.id().value())
                .param("customerId", account.customerId())
                .param("creditLineId", account.creditLineId())
                .param("currency", account.totalLimit().currencyCode())
                .param("totalLimit", account.totalLimit().amount())
                .param("balance", account.outstandingBalance().amount())
                .param("reserved", account.reserved().amount())
                .param("createdAt", Timestamp.from(account.createdAt()))
                .param("updatedAt", Timestamp.from(account.updatedAt()))
                .update();
        return inserted == 1;
    }

    @Override
    public Optional<Account> lockByCustomerId(UUID customerId) {
        return jdbc.sql(SELECT_BY_CUSTOMER + "for update")
                .param("customerId", customerId)
                .query(JdbcAccountRepository::toAccount)
                .optional();
    }

    @Override
    public Optional<Account> findByCustomerId(UUID customerId) {
        return jdbc.sql(SELECT_BY_CUSTOMER)
                .param("customerId", customerId)
                .query(JdbcAccountRepository::toAccount)
                .optional();
    }

    @Override
    public void update(Account account) {
        jdbc.sql("""
                update account
                set outstanding_balance = :balance,
                    reserved_amount = :reserved,
                    updated_at = :updatedAt,
                    last_billed_cycle_end = :lastBilledCycleEnd
                where id = :id
                """)
                .param("id", account.id().value())
                .param("balance", account.outstandingBalance().amount())
                .param("reserved", account.reserved().amount())
                .param("updatedAt", Timestamp.from(account.updatedAt()))
                .param("lastBilledCycleEnd", account.lastBilledCycleEnd().map(Timestamp::from).orElse(null),
                        Types.TIMESTAMP)
                .update();
    }

    @Override
    public void addReservation(Reservation reservation) {
        jdbc.sql("""
                insert into account_limit_reservation (id, account_id, amount, currency, created_at)
                values (:id, :accountId, :amount, :currency, :createdAt)
                """)
                .param("id", reservation.id())
                .param("accountId", reservation.accountId().value())
                .param("amount", reservation.amount().amount())
                .param("currency", reservation.amount().currencyCode())
                .param("createdAt", Timestamp.from(reservation.createdAt()))
                .update();
    }

    @Override
    public List<Reservation> unbilledReservationsBefore(AccountId accountId, Instant cycleEnd) {
        // Servida pelo índice parcial account_limit_reservation_unbilled_idx (V7).
        return jdbc.sql("""
                select id, account_id, amount, currency, created_at
                from account_limit_reservation
                where account_id = :accountId
                  and billed_cycle_end is null
                  and created_at < :cycleEnd
                order by created_at, id
                """)
                .param("accountId", accountId.value())
                .param("cycleEnd", Timestamp.from(cycleEnd))
                .query((row, rowNumber) -> new Reservation(
                        row.getObject("id", UUID.class),
                        new AccountId(row.getObject("account_id", UUID.class)),
                        Money.of(row.getBigDecimal("amount"), row.getString("currency")),
                        row.getTimestamp("created_at").toInstant()))
                .list();
    }

    @Override
    public void markBilled(AccountId accountId, Instant cycleEnd) {
        // Mesmo predicado da leitura: com a conta bloqueada, marca exatamente as reservas lidas.
        jdbc.sql("""
                update account_limit_reservation
                set billed_cycle_end = :cycleEnd
                where account_id = :accountId
                  and billed_cycle_end is null
                  and created_at < :cycleEnd
                """)
                .param("accountId", accountId.value())
                .param("cycleEnd", Timestamp.from(cycleEnd))
                .update();
    }

    @Override
    public void addPayment(AppliedPayment payment) {
        jdbc.sql("""
                insert into account_payment (id, account_id, amount, currency, created_at)
                values (:id, :accountId, :amount, :currency, :createdAt)
                """)
                .param("id", payment.id())
                .param("accountId", payment.accountId().value())
                .param("amount", payment.amount().amount())
                .param("currency", payment.amount().currencyCode())
                .param("createdAt", Timestamp.from(payment.createdAt()))
                .update();
    }

    private static Account toAccount(ResultSet row, int rowNumber) throws SQLException {
        var currency = row.getString("currency");
        return Account.restore(
                new AccountId(row.getObject("id", UUID.class)),
                row.getObject("customer_id", UUID.class),
                row.getObject("credit_line_id", UUID.class),
                Money.of(row.getBigDecimal("total_limit"), currency),
                Money.of(row.getBigDecimal("outstanding_balance"), currency),
                Money.of(row.getBigDecimal("reserved_amount"), currency),
                row.getTimestamp("created_at").toInstant(),
                row.getTimestamp("updated_at").toInstant(),
                Optional.ofNullable(row.getTimestamp("last_billed_cycle_end")).map(Timestamp::toInstant)
                        .orElse(null));
    }
}
