package com.eriksonwilliam.revolvingcredit.purchase.application;

import com.eriksonwilliam.revolvingcredit.account.AccountLimits;
import com.eriksonwilliam.revolvingcredit.account.AccountNotFoundException;
import com.eriksonwilliam.revolvingcredit.account.InsufficientAvailableLimitException;
import com.eriksonwilliam.revolvingcredit.account.LimitReservation;
import com.eriksonwilliam.revolvingcredit.purchase.application.PurchaseRefusedException.Reason;
import com.eriksonwilliam.revolvingcredit.purchase.domain.Purchase;
import com.eriksonwilliam.revolvingcredit.shared.CurrencyMismatchException;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.time.Clock;
import java.util.Objects;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;

/**
 * Caso de uso: autorizar uma compra contra o limite disponível.
 *
 * <p>Reserva de limite e registro da compra na mesma transação: se a gravação
 * da compra falhar, a reserva é desfeita; se a reserva for recusada, nada é
 * gravado. O identificador da compra é o da reserva, o que liga as duas.
 */
public class AuthorizePurchase {

    private final PurchaseRepository repository;
    private final PurchaseIdGenerator ids;
    private final AccountLimits accountLimits;
    private final Clock clock;

    public AuthorizePurchase(PurchaseRepository repository, PurchaseIdGenerator ids, AccountLimits accountLimits,
            Clock clock) {
        this.repository = repository;
        this.ids = ids;
        this.accountLimits = accountLimits;
        this.clock = clock;
    }

    /**
     * @return identificador da compra autorizada ou original em replay
     * @throws PurchaseRefusedException se não houver conta, limite disponível ou a moeda não for a da conta
     * @throws PurchaseKeyConflictException se a chave já foi usada com outros dados
     */
    @Transactional
    public AuthorizePurchaseResult execute(AuthorizePurchaseCommand command) {
        Objects.requireNonNull(command.ownerSubject(), "ownerSubject");
        Objects.requireNonNull(command.idempotencyKey(), "idempotencyKey");
        var amount = Money.ofExact(command.amount(), command.currency());
        var purchase = Purchase.authorize(ids.next(), command.customerId(), amount, clock.instant());

        if (!repository.claimKey(command.ownerSubject(), command.idempotencyKey(), purchase)) {
            var original = repository.findByKey(command.ownerSubject(), command.idempotencyKey())
                    .orElseThrow(() -> new IllegalStateException("chave reivindicada sem compra associada"));
            if (!original.customerId().equals(command.customerId()) || !original.amount().equals(amount)) {
                throw new PurchaseKeyConflictException(command.idempotencyKey());
            }
            return new AuthorizePurchaseResult(original.id().value(), true);
        }

        try {
            accountLimits.reserve(new LimitReservation(purchase.id().value(), purchase.customerId(), amount));
        } catch (InsufficientAvailableLimitException refused) {
            throw new PurchaseRefusedException(Reason.INSUFFICIENT_AVAILABLE_LIMIT, refused);
        } catch (AccountNotFoundException refused) {
            throw new PurchaseRefusedException(Reason.ACCOUNT_NOT_FOUND, refused);
        } catch (CurrencyMismatchException refused) {
            throw new PurchaseRefusedException(Reason.CURRENCY_MISMATCH, refused);
        }

        repository.add(purchase);
        return new AuthorizePurchaseResult(purchase.id().value(), false);
    }
}
