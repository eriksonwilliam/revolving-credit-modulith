package com.eriksonwilliam.revolvingcredit.customer.application;

import com.eriksonwilliam.revolvingcredit.customer.domain.Customer;
import com.eriksonwilliam.revolvingcredit.customer.domain.CustomerName;
import com.eriksonwilliam.revolvingcredit.customer.domain.EmailAddress;
import com.eriksonwilliam.revolvingcredit.customer.domain.IdentityDocument;
import java.time.Clock;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Transactional;

/**
 * Caso de uso: cadastrar cliente.
 *
 * <p>Gravação do cliente e publicação dos eventos acontecem na mesma transação.
 * Com o Event Publication Registry, cada evento publicado aqui vira um registro
 * de publicação gravado nessa transação: se ela falhar, nem o cliente nem as
 * publicações existem.
 */
public class CreateCustomer {

    private final CustomerRepository repository;
    private final CustomerIdGenerator ids;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public CreateCustomer(CustomerRepository repository, CustomerIdGenerator ids,
            ApplicationEventPublisher events, Clock clock) {
        this.repository = repository;
        this.ids = ids;
        this.events = events;
        this.clock = clock;
    }

    @Transactional
    public UUID execute(CreateCustomerCommand command) {
        var customer = Customer.register(
                ids.next(),
                new CustomerName(command.name()),
                new EmailAddress(command.email()),
                new IdentityDocument(command.documentCountry(), command.documentNumber()),
                clock.instant());

        repository.add(customer, command.ownerSubject());
        customer.pullDomainEvents().forEach(events::publishEvent);
        return customer.id().value();
    }
}
