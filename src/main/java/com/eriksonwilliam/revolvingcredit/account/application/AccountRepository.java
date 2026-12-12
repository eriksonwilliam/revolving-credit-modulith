package com.eriksonwilliam.revolvingcredit.account.application;

import com.eriksonwilliam.revolvingcredit.account.domain.Account;
import com.eriksonwilliam.revolvingcredit.account.domain.AccountId;
import com.eriksonwilliam.revolvingcredit.account.domain.AppliedPayment;
import com.eriksonwilliam.revolvingcredit.account.domain.Reservation;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Porta de persistência do agregado. Só as operações que os casos de uso usam. */
public interface AccountRepository {

    /**
     * Grava a conta se ainda não houver conta para a mesma linha de crédito ou cliente.
     *
     * @return {@code true} se gravou; {@code false} se já existia
     */
    boolean addIfAbsent(Account account);

    /**
     * Lê a conta do cliente e a mantém bloqueada até o fim da transação corrente,
     * para que reservas e faturamentos concorrentes da mesma conta sejam serializados.
     */
    Optional<Account> lockByCustomerId(UUID customerId);

    /** Lê a conta do cliente sem bloqueá-la; só para consulta. */
    Optional<Account> findByCustomerId(UUID customerId);

    /** Grava o estado de uma conta lida com {@link #lockByCustomerId}. */
    void update(Account account);

    void addReservation(Reservation reservation);

    /** Reservas da conta ainda não faturadas e criadas antes do corte, em ordem de criação. */
    List<Reservation> unbilledReservationsBefore(AccountId accountId, Instant cycleEnd);

    /**
     * Marca como faturadas no corte as reservas que {@link #unbilledReservationsBefore}
     * devolve. Só é exato com a conta bloqueada por {@link #lockByCustomerId}.
     */
    void markBilled(AccountId accountId, Instant cycleEnd);

    void addPayment(AppliedPayment payment);
}
