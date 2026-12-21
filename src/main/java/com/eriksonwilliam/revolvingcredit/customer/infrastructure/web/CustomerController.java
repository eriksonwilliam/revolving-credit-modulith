package com.eriksonwilliam.revolvingcredit.customer.infrastructure.web;

import com.eriksonwilliam.revolvingcredit.BusinessOperation;
import com.eriksonwilliam.revolvingcredit.BusinessOperation.Success;
import com.eriksonwilliam.revolvingcredit.customer.application.CreateCustomer;
import com.eriksonwilliam.revolvingcredit.customer.application.CreateCustomerCommand;
import com.eriksonwilliam.revolvingcredit.customer.application.DuplicateCustomerException;
import com.eriksonwilliam.revolvingcredit.customer.domain.InvalidCustomerDataException;
import io.micrometer.observation.ObservationRegistry;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Casca HTTP do cadastro: traduz a requisição e devolve só o id, sem dado pessoal. */
@RestController
@RequestMapping("/customers")
class CustomerController {

    private final CreateCustomer createCustomer;
    private final ObservationRegistry observations;

    CustomerController(CreateCustomer createCustomer, ObservationRegistry observations) {
        this.createCustomer = createCustomer;
        this.observations = observations;
    }

    /** A validação dos campos é do domínio; campo ausente vira 400 com o nome do campo. */
    record CreateCustomerRequest(String name, String email, String documentCountry, String documentNumber) {

        @Override
        public String toString() {
            return "CreateCustomerRequest[dados pessoais omitidos]";
        }
    }

    record CustomerCreatedResponse(UUID customerId) {
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    CustomerCreatedResponse create(@AuthenticationPrincipal Jwt jwt,
            @RequestBody CreateCustomerRequest request) {
        var command = new CreateCustomerCommand(
                request.name(), request.email(), request.documentCountry(), request.documentNumber(),
                jwt.getSubject());
        var customerId = BusinessOperation.named(observations, "credit.customer.registrations", "customer register")
                .invalidInput(InvalidCustomerDataException.class)
                .refusal(DuplicateCustomerException.class, "duplicate")
                .observe(() -> createCustomer.execute(command),
                        id -> Success.of("registered").withId("customer.id", id));
        return new CustomerCreatedResponse(customerId);
    }
}
