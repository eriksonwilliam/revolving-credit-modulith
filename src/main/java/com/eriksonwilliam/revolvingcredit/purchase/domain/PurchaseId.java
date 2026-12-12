package com.eriksonwilliam.revolvingcredit.purchase.domain;

import java.util.UUID;

public record PurchaseId(UUID value) {

    public PurchaseId {
        if (value == null) {
            throw new InvalidPurchaseDataException("id", "obrigatório");
        }
    }
}
