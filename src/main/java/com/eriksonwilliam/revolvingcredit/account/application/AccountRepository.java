package com.eriksonwilliam.revolvingcredit.account.application;

import com.eriksonwilliam.revolvingcredit.account.domain.Account;
import com.eriksonwilliam.revolvingcredit.account.domain.Reservation;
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
     * para que reservas concorrentes da mesma conta sejam serializadas.
     */
    Optional<Account> lockByCustomerId(UUID customerId);

    /** Grava o estado de uma conta lida com {@link #lockByCustomerId}. */
    void update(Account account);

    void addReservation(Reservation reservation);
}
