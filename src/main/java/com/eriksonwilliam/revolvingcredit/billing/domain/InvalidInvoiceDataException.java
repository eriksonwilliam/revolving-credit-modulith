package com.eriksonwilliam.revolvingcredit.billing.domain;

/** Dado da fatura rejeitado por uma regra do domínio. */
public class InvalidInvoiceDataException extends RuntimeException {

    private final String field;

    public InvalidInvoiceDataException(String field, String reason) {
        super("Dado inválido na fatura em '%s': %s".formatted(field, reason));
        this.field = field;
    }

    public String field() {
        return field;
    }
}
