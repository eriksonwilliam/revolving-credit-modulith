package com.eriksonwilliam.revolvingcredit.customer.infrastructure.web;

import com.eriksonwilliam.revolvingcredit.customer.application.CreateCustomer;
import com.eriksonwilliam.revolvingcredit.customer.application.CreateCustomerCommand;
import java.util.UUID;
import org.springframework.http.HttpStatus;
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

    CustomerController(CreateCustomer createCustomer) {
        this.createCustomer = createCustomer;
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
    CustomerCreatedResponse create(@RequestBody CreateCustomerRequest request) {
        return new CustomerCreatedResponse(createCustomer.execute(new CreateCustomerCommand(
                request.name(), request.email(), request.documentCountry(), request.documentNumber())));
    }
}
