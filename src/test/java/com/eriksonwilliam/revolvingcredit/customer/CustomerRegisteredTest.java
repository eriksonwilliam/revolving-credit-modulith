package com.eriksonwilliam.revolvingcredit.customer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CustomerRegisteredTest {

    @Test
    void construtorCurtoUsaAVersaoAtualDoContrato() {
        var evento = new CustomerRegistered(UUID.randomUUID(), Instant.EPOCH);

        assertThat(evento.version()).isEqualTo(CustomerRegistered.CURRENT_VERSION).isEqualTo(1);
    }

    @Test
    void exigeIdentificadorEInstante() {
        assertThatThrownBy(() -> new CustomerRegistered(null, Instant.EPOCH)).hasMessage("customerId");
        assertThatThrownBy(() -> new CustomerRegistered(UUID.randomUUID(), null)).hasMessage("occurredAt");
    }

    @Test
    void contratoSoTemIdentificadorEMetadados() {
        assertThat(CustomerRegistered.class.getRecordComponents())
                .extracting(component -> component.getName())
                .containsExactly("customerId", "occurredAt", "version");
    }
}
