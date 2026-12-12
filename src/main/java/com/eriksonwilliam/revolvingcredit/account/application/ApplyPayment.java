package com.eriksonwilliam.revolvingcredit.account.application;

import com.eriksonwilliam.revolvingcredit.account.AccountNotFoundException;
import com.eriksonwilliam.revolvingcredit.account.AccountPayments;
import com.eriksonwilliam.revolvingcredit.account.BalancePayment;
import java.time.Clock;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Caso de uso: baixar um pagamento do saldo devedor. Implementa a porta
 * publicada {@link AccountPayments}.
 *
 * <p>{@code MANDATORY}, como a reserva e o faturamento: a baixa só existe junto
 * com o pagamento de quem chama. Mesmo lock na linha da conta.
 */
public class ApplyPayment implements AccountPayments {

    private final AccountRepository repository;
    private final Clock clock;

    public ApplyPayment(AccountRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void applyPayment(BalancePayment request) {
        var account = repository.lockByCustomerId(request.customerId())
                .orElseThrow(() -> new AccountNotFoundException(request.customerId()));

        var payment = account.applyPayment(request.paymentId(), request.amount(), clock.instant());

        repository.update(account);
        repository.addPayment(payment);
    }
}
