package com.eriksonwilliam.revolvingcredit.creditline.application;

import com.eriksonwilliam.revolvingcredit.creditline.domain.CreditLine;
import java.util.Optional;
import java.util.UUID;

/** Porta de persistência do agregado. Só as operações que os casos de uso usam. */
public interface CreditLineRepository {

    /**
     * Grava a linha se o cliente ainda não tiver nenhuma.
     *
     * @return {@code true} se gravou; {@code false} se o cliente já tinha linha
     */
    boolean addIfAbsent(CreditLine creditLine);

    Optional<CreditLine> findByCustomerId(UUID customerId);

    /**
     * Grava as mudanças de uma linha existente, se ninguém a alterou desde a leitura.
     *
     * @throws ConcurrentCreditLineUpdateException se a versão lida não for mais a gravada
     */
    void update(CreditLine creditLine);
}
