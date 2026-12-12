package com.eriksonwilliam.revolvingcredit.account.application;

import com.eriksonwilliam.revolvingcredit.account.domain.AccountId;

/** Porta de geração de identificador: injetada para manter os testes determinísticos. */
@FunctionalInterface
public interface AccountIdGenerator {

    AccountId next();
}
