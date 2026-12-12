package com.eriksonwilliam.revolvingcredit.payment.application;

import java.util.UUID;

/** A chave de idempotência já foi usada com outra fatura ou outro valor. */
public class PaymentKeyConflictException extends RuntimeException {

    public PaymentKeyConflictException(UUID idempotencyKey) {
        super("Chave de idempotência %s já usada com outros dados".formatted(idempotencyKey));
    }
}
