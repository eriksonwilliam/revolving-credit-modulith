package com.eriksonwilliam.revolvingcredit.account;

import java.util.UUID;

/** O valor pedido é maior que o limite disponível da conta. */
public class InsufficientAvailableLimitException extends RuntimeException {

    public InsufficientAvailableLimitException(UUID customerId) {
        super("Limite disponível insuficiente na conta do cliente %s".formatted(customerId));
    }
}
