package com.eriksonwilliam.revolvingcredit.customer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CustomerCreatedTest {

    @Test
    void construtorCurtoUsaAVersaoAtualDoContrato() {
        var evento = new CustomerCreated(UUID.randomUUID(), Instant.EPOCH);

        assertThat(evento.version()).isEqualTo(CustomerCreated.CURRENT_VERSION).isEqualTo(1);
    }

    @Test
    void exigeIdentificadorEInstante() {
        assertThatThrownBy(() -> new CustomerCreated(null, Instant.EPOCH)).hasMessage("customerId");
        assertThatThrownBy(() -> new CustomerCreated(UUID.randomUUID(), null)).hasMessage("occurredAt");
    }

    @Test
    void contratoSoTemIdentificadorEMetadados() {
        assertThat(CustomerCreated.class.getRecordComponents())
                .extracting(component -> component.getName())
                .containsExactly("customerId", "occurredAt", "version");
    }
}
