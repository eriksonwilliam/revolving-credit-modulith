package com.eriksonwilliam.revolvingcredit.account.application;

import com.eriksonwilliam.revolvingcredit.account.AccountLimits;
import com.eriksonwilliam.revolvingcredit.account.AccountNotFoundException;
import com.eriksonwilliam.revolvingcredit.account.LimitReservation;
import java.time.Clock;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Caso de uso: reservar limite. Implementa a porta publicada {@link AccountLimits}.
 *
 * <p>{@code MANDATORY}: só roda dentro da transação de quem chama, para que a
 * reserva seja confirmada ou desfeita junto com o registro que a motivou.
 *
 * <p>A conta é lida com lock ({@code SELECT ... FOR UPDATE}): uma segunda
 * reserva da mesma conta espera a primeira terminar e decide sobre o disponível
 * já atualizado. Ver docs/modules/account.md.
 */
public class ReserveLimit implements AccountLimits {

    private final AccountRepository repository;
    private final Clock clock;

    public ReserveLimit(AccountRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void reserve(LimitReservation request) {
        var account = repository.lockByCustomerId(request.customerId())
                .orElseThrow(() -> new AccountNotFoundException(request.customerId()));

        var reservation = account.reserve(request.reservationId(), request.amount(), clock.instant());

        repository.update(account);
        repository.addReservation(reservation);
    }
}
