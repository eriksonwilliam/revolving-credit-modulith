package com.eriksonwilliam.revolvingcredit.account.domain;

/** Dado da conta rejeitado por uma regra do domínio. */
public class InvalidAccountDataException extends RuntimeException {

    private final String field;

    public InvalidAccountDataException(String field, String reason) {
        super("Dado inválido na conta em '%s': %s".formatted(field, reason));
        this.field = field;
    }

    public String field() {
        return field;
    }
}
