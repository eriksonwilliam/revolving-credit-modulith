package com.eriksonwilliam.revolvingcredit.account.application;

import com.eriksonwilliam.revolvingcredit.account.domain.Account;
import com.eriksonwilliam.revolvingcredit.account.domain.AccountId;
import com.eriksonwilliam.revolvingcredit.account.domain.AppliedPayment;
import com.eriksonwilliam.revolvingcredit.account.domain.Reservation;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Fake da porta com as mesmas unicidades da tabela: uma conta por cliente e por linha de crédito. */
class InMemoryAccountRepository implements AccountRepository {

    final Map<UUID, Account> byCustomer = new LinkedHashMap<>();
    final List<Reservation> reservations = new ArrayList<>();
    final Map<UUID, Instant> billedCycleEnd = new LinkedHashMap<>();
    final List<AppliedPayment> payments = new ArrayList<>();

    @Override
    public boolean addIfAbsent(Account account) {
        boolean exists = byCustomer.values().stream().anyMatch(existing ->
                existing.customerId().equals(account.customerId())
                        || existing.creditLineId().equals(account.creditLineId()));
        if (exists) {
            return false;
        }
        byCustomer.put(account.customerId(), account);
        return true;
    }

    @Override
    public Optional<Account> findByCustomerId(UUID customerId) {
        return lockByCustomerId(customerId);
    }

    @Override
    public Optional<Account> lockByCustomerId(UUID customerId) {
        return Optional.ofNullable(byCustomer.get(customerId)).map(account -> Account.restore(
                account.id(), account.customerId(), account.creditLineId(), account.totalLimit(),
                account.outstandingBalance(), account.reserved(), account.createdAt(), account.updatedAt(),
                account.lastBilledCycleEnd().orElse(null)));
    }

    @Override
    public void update(Account account) {
        byCustomer.put(account.customerId(), account);
    }

    @Override
    public void addReservation(Reservation reservation) {
        reservations.add(reservation);
    }

    @Override
    public List<Reservation> unbilledReservationsBefore(AccountId accountId, Instant cycleEnd) {
        return reservations.stream()
                .filter(reservation -> reservation.accountId().equals(accountId)
                        && !billedCycleEnd.containsKey(reservation.id())
                        && reservation.createdAt().isBefore(cycleEnd))
                .toList();
    }

    @Override
    public void markBilled(AccountId accountId, Instant cycleEnd) {
        unbilledReservationsBefore(accountId, cycleEnd)
                .forEach(reservation -> billedCycleEnd.put(reservation.id(), cycleEnd));
    }

    @Override
    public void addPayment(AppliedPayment payment) {
        payments.add(payment);
    }
}
