package com.eriksonwilliam.revolvingcredit.customer.application;

import com.eriksonwilliam.revolvingcredit.customer.domain.Customer;
import com.eriksonwilliam.revolvingcredit.customer.domain.CustomerId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** Fake da porta com as mesmas regras de unicidade das constraints da tabela. */
class InMemoryCustomerRepository implements CustomerRepository {

    final Map<CustomerId, Customer> customers = new LinkedHashMap<>();
    final Map<CustomerId, String> owners = new LinkedHashMap<>();

    @Override
    public void add(Customer customer, String ownerSubject) {
        boolean duplicate = customers.values().stream().anyMatch(existing ->
                existing.id().equals(customer.id())
                        || existing.email().equals(customer.email())
                        || existing.document().equals(customer.document()));
        if (duplicate) {
            throw new DuplicateCustomerException(new IllegalStateException("violação de unicidade simulada"));
        }
        customers.put(customer.id(), customer);
        owners.put(customer.id(), ownerSubject);
    }

    @Override
    public Optional<Customer> findById(CustomerId id) {
        return Optional.ofNullable(customers.get(id));
    }
}
