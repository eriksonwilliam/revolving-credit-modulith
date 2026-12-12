package com.eriksonwilliam.revolvingcredit.account.domain;

import com.eriksonwilliam.revolvingcredit.account.InsufficientAvailableLimitException;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Agregado raiz da conta rotativa.
 *
 * <p>Invariantes:
 * <ul>
 *   <li>identificador, cliente, linha de crédito, valores e datas sempre presentes;</li>
 *   <li>limite total maior que zero; saldo devedor e reservado nunca negativos;</li>
 *   <li>limite, saldo e reservado na mesma moeda;</li>
 *   <li>disponível = limite total - saldo devedor - reservado, nunca negativo;</li>
 *   <li>{@code updatedAt} nunca é anterior a {@code createdAt} e nunca retrocede.</li>
 * </ul>
 *
 * <p>O saldo devedor nasce zerado e nenhuma operação desta fase o altera: quem
 * transforma reserva em saldo é o fechamento de fatura, numa fase futura.
 *
 * <p>Igualdade pelo identificador.
 */
public final class Account {

    private final AccountId id;
    private final UUID customerId;
    private final UUID creditLineId;
    private final Money totalLimit;
    private final Money outstandingBalance;
    private Money reserved;
    private final Instant createdAt;
    private Instant updatedAt;

    private Account(AccountId id, UUID customerId, UUID creditLineId, Money totalLimit, Money outstandingBalance,
            Money reserved, Instant createdAt, Instant updatedAt) {
        this.id = Objects.requireNonNull(id, "id");
        if (customerId == null) {
            throw new InvalidAccountDataException("customerId", "obrigatório");
        }
        if (creditLineId == null) {
            throw new InvalidAccountDataException("creditLineId", "obrigatório");
        }
        this.customerId = customerId;
        this.creditLineId = creditLineId;
        this.totalLimit = Objects.requireNonNull(totalLimit, "totalLimit");
        this.outstandingBalance = Objects.requireNonNull(outstandingBalance, "outstandingBalance");
        this.reserved = Objects.requireNonNull(reserved, "reserved");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
        if (!totalLimit.isPositive()) {
            throw new InvalidAccountDataException("totalLimit", "deve ser maior que zero");
        }
        if (!totalLimit.currency().equals(outstandingBalance.currency())
                || !totalLimit.currency().equals(reserved.currency())) {
            throw new InvalidAccountDataException("currency", "limite, saldo e reservado devem ter a mesma moeda");
        }
        if (outstandingBalance.isNegative()) {
            throw new InvalidAccountDataException("outstandingBalance", "não pode ser negativo");
        }
        if (reserved.isNegative()) {
            throw new InvalidAccountDataException("reserved", "não pode ser negativo");
        }
        if (available().isNegative()) {
            throw new InvalidAccountDataException("reserved", "saldo e reservado excedem o limite total");
        }
        if (updatedAt.isBefore(createdAt)) {
            throw new InvalidAccountDataException("updatedAt", "não pode ser anterior a createdAt");
        }
    }

    /** Abre a conta com o limite aprovado, sem saldo e sem reserva. */
    public static Account open(AccountId id, UUID customerId, UUID creditLineId, Money totalLimit, Instant now) {
        Objects.requireNonNull(totalLimit, "totalLimit");
        var zero = Money.zero(totalLimit.currency());
        return new Account(id, customerId, creditLineId, totalLimit, zero, zero, now, now);
    }

    /** Reconstrói uma conta já persistida. */
    public static Account restore(AccountId id, UUID customerId, UUID creditLineId, Money totalLimit,
            Money outstandingBalance, Money reserved, Instant createdAt, Instant updatedAt) {
        return new Account(id, customerId, creditLineId, totalLimit, outstandingBalance, reserved, createdAt,
                updatedAt);
    }

    public Money available() {
        return totalLimit.minus(outstandingBalance).minus(reserved);
    }

    /**
     * Reserva o valor no disponível.
     *
     * @throws InvalidAccountDataException se o valor não for maior que zero
     * @throws com.eriksonwilliam.revolvingcredit.shared.CurrencyMismatchException se a moeda não for a da conta
     * @throws InsufficientAvailableLimitException se o valor for maior que o disponível
     */
    public Reservation reserve(UUID reservationId, Money amount, Instant now) {
        Objects.requireNonNull(reservationId, "reservationId");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(now, "now");
        if (!amount.isPositive()) {
            throw new InvalidAccountDataException("amount", "deve ser maior que zero");
        }
        if (amount.isGreaterThan(available())) {
            throw new InsufficientAvailableLimitException(customerId);
        }
        if (now.isBefore(updatedAt)) {
            throw new InvalidAccountDataException("updatedAt", "não pode retroceder");
        }
        reserved = reserved.plus(amount);
        updatedAt = now;
        return new Reservation(reservationId, id, amount, now);
    }

    public AccountId id() {
        return id;
    }

    public UUID customerId() {
        return customerId;
    }

    public UUID creditLineId() {
        return creditLineId;
    }

    public Money totalLimit() {
        return totalLimit;
    }

    public Money outstandingBalance() {
        return outstandingBalance;
    }

    public Money reserved() {
        return reserved;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Account that && id.equals(that.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return "Account[id=%s]".formatted(id.value());
    }
}
