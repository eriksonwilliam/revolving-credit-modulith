package com.eriksonwilliam.revolvingcredit.creditline.application;

import java.util.UUID;

public class CreditLineNotFoundException extends RuntimeException {

    public CreditLineNotFoundException(UUID customerId) {
        super("Linha de crédito do cliente %s não encontrada".formatted(customerId));
    }
}
