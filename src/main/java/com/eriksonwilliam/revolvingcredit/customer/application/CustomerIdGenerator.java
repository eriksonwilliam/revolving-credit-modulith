package com.eriksonwilliam.revolvingcredit.customer.application;

import com.eriksonwilliam.revolvingcredit.customer.domain.CustomerId;

/** Porta de geração de identificador: injetada para manter os testes determinísticos. */
@FunctionalInterface
public interface CustomerIdGenerator {

    CustomerId next();
}
