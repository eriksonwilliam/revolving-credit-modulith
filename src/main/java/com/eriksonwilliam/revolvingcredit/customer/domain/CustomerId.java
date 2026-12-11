package com.eriksonwilliam.revolvingcredit.customer.domain;

import java.util.UUID;

public record CustomerId(UUID value) {

    public CustomerId {
        if (value == null) {
            throw new InvalidCustomerDataException("id", "obrigatório");
        }
    }
}
