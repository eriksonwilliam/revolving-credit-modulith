package com.eriksonwilliam.revolvingcredit.payment.application;

/** O evento chegou numa versão de contrato que este módulo não conhece. */
public class UnsupportedEventVersionException extends RuntimeException {

    public UnsupportedEventVersionException(int version) {
        super("Versão de evento não suportada: %d".formatted(version));
    }
}
