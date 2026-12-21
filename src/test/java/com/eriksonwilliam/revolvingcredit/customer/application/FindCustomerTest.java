package com.eriksonwilliam.revolvingcredit.customer.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.customer.domain.Customer;
import com.eriksonwilliam.revolvingcredit.customer.domain.CustomerId;
import com.eriksonwilliam.revolvingcredit.customer.domain.CustomerName;
import com.eriksonwilliam.revolvingcredit.customer.domain.EmailAddress;
import com.eriksonwilliam.revolvingcredit.customer.domain.IdentityDocument;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FindCustomerTest {

    private static final Instant CRIACAO = Instant.parse("2026-03-01T09:30:00Z");

    private final InMemoryCustomerRepository repository = new InMemoryCustomerRepository();
    private final FindCustomer findCustomer = new FindCustomer(repository);

    @Test
    void devolveAVisaoDoCliente() {
        var id = UUID.randomUUID();
        repository.add(Customer.register(new CustomerId(id), new CustomerName("Ana Souza"),
                new EmailAddress("ana@example.com"), new IdentityDocument("BR", "12345678"), CRIACAO), "dono-teste");

        var visao = findCustomer.byId(id);

        assertThat(visao).isEqualTo(new CustomerView(id, "Ana Souza", "ana@example.com", "BR", "12345678",
                "ACTIVE", CRIACAO, CRIACAO));
    }

    @Test
    void clienteInexistenteGeraErroTipado() {
        var id = UUID.randomUUID();

        assertThatThrownBy(() -> findCustomer.byId(id))
                .isInstanceOf(CustomerNotFoundException.class)
                .hasMessageContaining(id.toString());
    }

    @Test
    void visaoNaoExpoeDadosPessoaisNoToString() {
        var visao = new CustomerView(new UUID(0, 7), "Ana Souza", "ana@example.com", "BR", "12345678",
                "ACTIVE", CRIACAO, CRIACAO);

        assertThat(visao.toString())
                .isEqualTo("CustomerView[id=00000000-0000-0000-0000-000000000007, status=ACTIVE]");
    }
}
