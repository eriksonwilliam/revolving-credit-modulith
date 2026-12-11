package com.eriksonwilliam.revolvingcredit.creditline.domain;

/** Dado da linha de crédito rejeitado por uma regra do domínio. */
public class InvalidCreditLineDataException extends RuntimeException {

    private final String field;

    public InvalidCreditLineDataException(String field, String reason) {
        super("Dado inválido na linha de crédito em '%s': %s".formatted(field, reason));
        this.field = field;
    }

    public String field() {
        return field;
    }
}
