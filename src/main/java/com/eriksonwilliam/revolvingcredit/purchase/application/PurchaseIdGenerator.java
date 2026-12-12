package com.eriksonwilliam.revolvingcredit.purchase.application;

import com.eriksonwilliam.revolvingcredit.purchase.domain.PurchaseId;

/** Porta de geração de identificador: injetada para manter os testes determinísticos. */
@FunctionalInterface
public interface PurchaseIdGenerator {

    PurchaseId next();
}
