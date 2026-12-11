package com.eriksonwilliam.revolvingcredit.customer.domain;

import com.eriksonwilliam.revolvingcredit.customer.CustomerRegistered;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Agregado raiz do cadastro de clientes.
 *
 * <p>Invariantes:
 * <ul>
 *   <li>identificador, nome, e-mail, documento, situação e datas sempre presentes;</li>
 *   <li>o documento nunca muda: é parte da identidade de negócio;</li>
 *   <li>{@code updatedAt} nunca é anterior a {@code createdAt} e nunca retrocede;</li>
 *   <li>cliente inativo não tem dados cadastrais alterados.</li>
 * </ul>
 *
 * <p>Igualdade pelo identificador.
 */
public final class Customer {

    private final CustomerId id;
    private CustomerName name;
    private EmailAddress email;
    private final IdentityDocument document;
    private CustomerStatus status;
    private final Instant createdAt;
    private Instant updatedAt;
    private final List<Object> domainEvents = new ArrayList<>();

    private Customer(CustomerId id, CustomerName name, EmailAddress email, IdentityDocument document,
            CustomerStatus status, Instant createdAt, Instant updatedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.name = Objects.requireNonNull(name, "name");
        this.email = Objects.requireNonNull(email, "email");
        this.document = Objects.requireNonNull(document, "document");
        this.status = Objects.requireNonNull(status, "status");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
        if (updatedAt.isBefore(createdAt)) {
            throw new InvalidCustomerDataException("updatedAt", "não pode ser anterior a createdAt");
        }
    }

    /** Cadastra um novo cliente ativo e registra {@link CustomerRegistered}. */
    public static Customer register(CustomerId id, CustomerName name, EmailAddress email,
            IdentityDocument document, Instant now) {
        var customer = new Customer(id, name, email, document, CustomerStatus.ACTIVE, now, now);
        customer.domainEvents.add(new CustomerRegistered(id.value(), now));
        return customer;
    }

    /** Reconstrói um cliente já persistido, sem registrar eventos. */
    public static Customer restore(CustomerId id, CustomerName name, EmailAddress email,
            IdentityDocument document, CustomerStatus status, Instant createdAt, Instant updatedAt) {
        return new Customer(id, name, email, document, status, createdAt, updatedAt);
    }

    public void rename(CustomerName newName, Instant now) {
        Objects.requireNonNull(newName, "newName");
        ensureActive();
        if (!name.equals(newName)) {
            name = newName;
            touch(now);
        }
    }

    public void changeEmail(EmailAddress newEmail, Instant now) {
        Objects.requireNonNull(newEmail, "newEmail");
        ensureActive();
        if (!email.equals(newEmail)) {
            email = newEmail;
            touch(now);
        }
    }

    public void deactivate(Instant now) {
        if (status == CustomerStatus.ACTIVE) {
            status = CustomerStatus.INACTIVE;
            touch(now);
        }
    }

    /** Entrega os eventos registrados desde a última chamada e os esquece. */
    public List<Object> pullDomainEvents() {
        var events = List.copyOf(domainEvents);
        domainEvents.clear();
        return events;
    }

    private void ensureActive() {
        if (status != CustomerStatus.ACTIVE) {
            throw new CustomerStateException("Cliente inativo não pode ter dados cadastrais alterados");
        }
    }

    private void touch(Instant now) {
        Objects.requireNonNull(now, "now");
        if (now.isBefore(updatedAt)) {
            throw new InvalidCustomerDataException("updatedAt", "não pode retroceder");
        }
        updatedAt = now;
    }

    public CustomerId id() {
        return id;
    }

    public CustomerName name() {
        return name;
    }

    public EmailAddress email() {
        return email;
    }

    public IdentityDocument document() {
        return document;
    }

    public CustomerStatus status() {
        return status;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Customer that && id.equals(that.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return "Customer[id=%s, status=%s]".formatted(id.value(), status);
    }
}
