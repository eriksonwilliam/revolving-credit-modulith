package com.eriksonwilliam.revolvingcredit.customer.application;

import com.eriksonwilliam.revolvingcredit.customer.domain.Customer;
import com.eriksonwilliam.revolvingcredit.customer.domain.CustomerId;
import java.util.Optional;

/** Porta de persistência do agregado. Só as operações que os casos de uso usam. */
public interface CustomerRepository {

    /**
     * Grava um cliente novo, vinculado ao sujeito autenticado dono dele.
     *
     * @throws DuplicateCustomerException se já existir cliente com o mesmo e-mail ou documento
     */
    void add(Customer customer, String ownerSubject);

    Optional<Customer> findById(CustomerId id);
}
