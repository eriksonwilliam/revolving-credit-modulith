package com.eriksonwilliam.revolvingcredit.payment.domain;

/** Dado da fatura a pagar rejeitado por uma regra do domínio. */
public class InvalidPayableInvoiceException extends RuntimeException {

    private final String field;

    public InvalidPayableInvoiceException(String field, String reason) {
        super("Dado inválido na fatura a pagar em '%s': %s".formatted(field, reason));
        this.field = field;
    }

    public String field() {
        return field;
    }
}
