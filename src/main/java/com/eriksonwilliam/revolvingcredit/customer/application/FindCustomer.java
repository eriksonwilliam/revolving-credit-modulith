package com.eriksonwilliam.revolvingcredit.customer.application;

import com.eriksonwilliam.revolvingcredit.customer.domain.CustomerId;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;

/** Caso de uso: consultar cliente por identificador. */
public class FindCustomer {

    private final CustomerRepository repository;

    public FindCustomer(CustomerRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public CustomerView byId(UUID id) {
        return repository.findById(new CustomerId(id))
                .map(CustomerView::from)
                .orElseThrow(() -> new CustomerNotFoundException(id));
    }
}
