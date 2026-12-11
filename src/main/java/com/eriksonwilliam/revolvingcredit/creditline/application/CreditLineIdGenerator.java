package com.eriksonwilliam.revolvingcredit.creditline.application;

import com.eriksonwilliam.revolvingcredit.creditline.domain.CreditLineId;

/** Porta de geração de identificador: injetada para manter os testes determinísticos. */
@FunctionalInterface
public interface CreditLineIdGenerator {

    CreditLineId next();
}
