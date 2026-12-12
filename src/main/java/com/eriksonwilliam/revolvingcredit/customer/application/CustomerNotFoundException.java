package com.eriksonwilliam.revolvingcredit.customer.application;

import java.util.UUID;

public class CustomerNotFoundException extends RuntimeException {

    public CustomerNotFoundException(UUID id) {
        super("Cliente %s não encontrado".formatted(id));
    }
}
