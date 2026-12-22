package com.eriksonwilliam.revolvingcredit.purchase.application;

import com.eriksonwilliam.revolvingcredit.purchase.domain.Purchase;
import java.util.Optional;
import java.util.UUID;

/** Porta de persistência do agregado. Só as operações que os casos de uso usam. */
public interface PurchaseRepository {

    /**
     * Reivindica a chave para este dono e esta compra dentro da transação atual.
     *
     * @return {@code true} se a chave foi inserida; {@code false} se já existe
     */
    boolean claimKey(String ownerSubject, UUID idempotencyKey, Purchase purchase);

    Optional<Purchase> findByKey(String ownerSubject, UUID idempotencyKey);

    void add(Purchase purchase);
}
