package com.eriksonwilliam.revolvingcredit.customer.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class CustomerIdTest {

    @Test
    void igualdadePorValor() {
        var uuid = UUID.randomUUID();
        assertThat(new CustomerId(uuid)).isEqualTo(new CustomerId(uuid));
    }

    @Test
    void rejeitaNulo() {
        var erro = catchThrowableOfType(InvalidCustomerDataException.class, () -> new CustomerId(null));

        assertThat(erro.field()).isEqualTo("id");
        assertThat(erro).hasMessage("Dado cadastral inválido em 'id': obrigatório");
    }
}
