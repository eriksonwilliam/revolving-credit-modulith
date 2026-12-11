package com.eriksonwilliam.revolvingcredit.customer.application;

import com.eriksonwilliam.revolvingcredit.customer.domain.Customer;
import java.time.Instant;
import java.util.UUID;

/** Leitura de um cliente para quem consulta; não expõe o agregado. */
public record CustomerView(UUID id, String name, String email, String documentCountry, String documentNumber,
        String status, Instant createdAt, Instant updatedAt) {

    static CustomerView from(Customer customer) {
        return new CustomerView(
                customer.id().value(),
                customer.name().value(),
                customer.email().value(),
                customer.document().country(),
                customer.document().number(),
                customer.status().name(),
                customer.createdAt(),
                customer.updatedAt());
    }

    @Override
    public String toString() {
        return "CustomerView[id=%s, status=%s]".formatted(id, status);
    }
}
