package com.eriksonwilliam.revolvingcredit.customer.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.customer.CustomerRegistered;
import com.eriksonwilliam.revolvingcredit.customer.domain.CustomerId;
import com.eriksonwilliam.revolvingcredit.customer.domain.CustomerStatus;
import com.eriksonwilliam.revolvingcredit.customer.domain.InvalidCustomerDataException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class CreateCustomerTest {

    private static final Instant AGORA = Instant.parse("2026-03-01T09:30:00Z");

    private final InMemoryCustomerRepository repository = new InMemoryCustomerRepository();
    private final List<Object> publicados = new ArrayList<>();
    private final AtomicInteger sequencia = new AtomicInteger();
    private final CreateCustomer createCustomer = new CreateCustomer(
            repository,
            () -> new CustomerId(new UUID(0, sequencia.incrementAndGet())),
            publicados::add,
            Clock.fixed(AGORA, ZoneOffset.UTC));

    private static final String DONO = "dono-teste";

    private static CreateCustomerCommand comando(String email, String documento) {
        return new CreateCustomerCommand("Ana Souza", email, "BR", documento, DONO);
    }

    @Test
    void criaClienteAtivoEDevolveOIdentificador() {
        var id = createCustomer.execute(comando("Ana@Example.com", "123.456.78"));

        assertThat(id).isEqualTo(new UUID(0, 1));
        var gravado = repository.customers.get(new CustomerId(id));
        assertThat(gravado.status()).isEqualTo(CustomerStatus.ACTIVE);
        assertThat(gravado.email().value()).isEqualTo("ana@example.com");
        assertThat(gravado.document().number()).isEqualTo("12345678");
        assertThat(gravado.createdAt()).isEqualTo(AGORA);
        assertThat(repository.owners.get(new CustomerId(id))).isEqualTo(DONO);
    }

    @Test
    void publicaCustomerRegisteredDepoisDeGravar() {
        var id = createCustomer.execute(comando("ana@example.com", "12345678"));

        assertThat(publicados).containsExactly(new CustomerRegistered(id, AGORA));
    }

    @Test
    void duplicidadeDeEmailNaoPublicaEvento() {
        createCustomer.execute(comando("ana@example.com", "12345678"));
        publicados.clear();

        assertThatThrownBy(() -> createCustomer.execute(comando("ANA@example.com", "87654321")))
                .isInstanceOf(DuplicateCustomerException.class)
                .hasMessageNotContaining("ana@example.com");
        assertThat(publicados).isEmpty();
        assertThat(repository.customers).hasSize(1);
    }

    @Test
    void duplicidadeDeDocumentoNaoPublicaEvento() {
        createCustomer.execute(comando("ana@example.com", "12345678"));
        publicados.clear();

        assertThatThrownBy(() -> createCustomer.execute(comando("outra@example.com", "1234-5678")))
                .isInstanceOf(DuplicateCustomerException.class);
        assertThat(publicados).isEmpty();
    }

    @Test
    void dadoInvalidoNaoGravaNemPublica() {
        assertThatThrownBy(() -> createCustomer.execute(comando("email-invalido", "12345678")))
                .isInstanceOf(InvalidCustomerDataException.class);

        assertThat(repository.customers).isEmpty();
        assertThat(publicados).isEmpty();
    }

    @Test
    void comandoNaoExpoeDadosPessoaisNoToString() {
        assertThat(comando("ana@example.com", "12345678").toString())
                .doesNotContain("Ana", "ana@example.com", "12345678");
    }
}
