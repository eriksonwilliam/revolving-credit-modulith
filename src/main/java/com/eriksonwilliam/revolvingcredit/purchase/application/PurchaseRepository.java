package com.eriksonwilliam.revolvingcredit.purchase.application;

import com.eriksonwilliam.revolvingcredit.purchase.domain.Purchase;

/** Porta de persistência do agregado. Só as operações que os casos de uso usam. */
public interface PurchaseRepository {

    void add(Purchase purchase);
}
