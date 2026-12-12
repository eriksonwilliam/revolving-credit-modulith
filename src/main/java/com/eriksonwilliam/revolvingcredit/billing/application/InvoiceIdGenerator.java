package com.eriksonwilliam.revolvingcredit.billing.application;

import com.eriksonwilliam.revolvingcredit.billing.domain.InvoiceId;

/** Porta de geração de identificador: injetada para manter os testes determinísticos. */
@FunctionalInterface
public interface InvoiceIdGenerator {

    InvoiceId next();
}
