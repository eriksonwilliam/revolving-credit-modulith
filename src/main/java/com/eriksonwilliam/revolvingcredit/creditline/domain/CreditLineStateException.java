package com.eriksonwilliam.revolvingcredit.creditline.domain;

/** Operação não permitida na situação atual da linha de crédito. */
public class CreditLineStateException extends RuntimeException {

    public CreditLineStateException(String message) {
        super(message);
    }
}
