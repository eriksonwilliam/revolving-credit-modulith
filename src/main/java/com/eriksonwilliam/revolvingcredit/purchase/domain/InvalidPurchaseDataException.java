package com.eriksonwilliam.revolvingcredit.purchase.domain;

/** Dado da compra rejeitado por uma regra do domínio. */
public class InvalidPurchaseDataException extends RuntimeException {

    private final String field;

    public InvalidPurchaseDataException(String field, String reason) {
        super("Dado inválido na compra em '%s': %s".formatted(field, reason));
        this.field = field;
    }

    public String field() {
        return field;
    }
}
