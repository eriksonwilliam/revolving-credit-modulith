package com.eriksonwilliam.revolvingcredit.purchase.application;

import java.util.UUID;

/** A chave deste dono já foi usada para uma compra com outros dados. */
public class PurchaseKeyConflictException extends RuntimeException {

    public PurchaseKeyConflictException(UUID idempotencyKey) {
        super("Chave de idempotência %s já usada com outros dados".formatted(idempotencyKey));
    }
}
