package com.eriksonwilliam.revolvingcredit.account.application;

import com.eriksonwilliam.revolvingcredit.account.AccountBilling;
import com.eriksonwilliam.revolvingcredit.account.AccountNotFoundException;
import com.eriksonwilliam.revolvingcredit.account.BilledCycle;
import com.eriksonwilliam.revolvingcredit.account.BilledReservation;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Caso de uso: faturar um ciclo. Implementa a porta publicada {@link AccountBilling}.
 *
 * <p>{@code MANDATORY}, como a reserva: o faturamento só existe junto com a
 * fatura de quem chama.
 *
 * <p>A conta é lida com o mesmo lock da reserva. Enquanto ele é mantido nenhuma
 * reserva nova entra na conta, então as reservas lidas são exatamente as que
 * são marcadas como faturadas.
 */
public class BillCycle implements AccountBilling {

    private final AccountRepository repository;
    private final Clock clock;

    public BillCycle(AccountRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public BilledCycle bill(UUID customerId, Instant cycleEnd) {
        var account = repository.lockByCustomerId(customerId)
                .orElseThrow(() -> new AccountNotFoundException(customerId));
        var reservations = repository.unbilledReservationsBefore(account.id(), cycleEnd);

        var total = account.bill(cycleEnd, reservations, clock.instant());

        repository.update(account);
        repository.markBilled(account.id(), cycleEnd);
        return new BilledCycle(customerId, cycleEnd, total, reservations.stream()
                .map(reservation -> new BilledReservation(reservation.id(), reservation.amount(),
                        reservation.createdAt()))
                .toList());
    }
}
