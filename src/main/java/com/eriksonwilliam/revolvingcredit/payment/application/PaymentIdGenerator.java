package com.eriksonwilliam.revolvingcredit.payment.application;

import java.util.UUID;

/** Porta de geração de identificador: injetada para manter os testes determinísticos. */
@FunctionalInterface
public interface PaymentIdGenerator {

    UUID next();
}
