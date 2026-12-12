package com.eriksonwilliam.revolvingcredit.customer.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.eriksonwilliam.revolvingcredit.customer.infrastructure.web.CustomerController.CreateCustomerRequest;
import org.junit.jupiter.api.Test;

class CreateCustomerRequestTest {

    @Test
    void toStringNaoExpoeDadosPessoais() {
        var request = new CreateCustomerRequest("Maria Teste", "maria@example.com", "BR", "12345678900");

        assertThat(request.toString()).doesNotContain("Maria", "maria@example.com", "12345678900");
    }
}
