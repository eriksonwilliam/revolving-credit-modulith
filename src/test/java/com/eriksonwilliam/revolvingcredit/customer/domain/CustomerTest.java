package com.eriksonwilliam.revolvingcredit.customer.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.customer.CustomerRegistered;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CustomerTest {

    private static final Instant CRIACAO = Instant.parse("2026-01-10T12:00:00Z");
    private static final Instant DEPOIS = CRIACAO.plusSeconds(60);

    private final CustomerId id = new CustomerId(UUID.fromString("00000000-0000-0000-0000-000000000001"));
    private final CustomerName nome = new CustomerName("Ana Souza");
    private final EmailAddress email = new EmailAddress("ana@example.com");
    private final IdentityDocument documento = new IdentityDocument("BR", "12345678");

    private Customer cadastrar() {
        return Customer.register(id, nome, email, documento, CRIACAO);
    }

    @Test
    void cadastroCriaClienteAtivoComDatasIguais() {
        var cliente = cadastrar();

        assertThat(cliente.id()).isEqualTo(id);
        assertThat(cliente.name()).isEqualTo(nome);
        assertThat(cliente.email()).isEqualTo(email);
        assertThat(cliente.document()).isEqualTo(documento);
        assertThat(cliente.status()).isEqualTo(CustomerStatus.ACTIVE);
        assertThat(cliente.createdAt()).isEqualTo(CRIACAO);
        assertThat(cliente.updatedAt()).isEqualTo(CRIACAO);
    }

    @Test
    void cadastroRegistraCustomerRegisteredSemDadosPessoais() {
        var eventos = cadastrar().pullDomainEvents();

        assertThat(eventos).containsExactly(new CustomerRegistered(id.value(), CRIACAO, CustomerRegistered.CURRENT_VERSION));
    }

    @Test
    void eventosSaoEntreguesUmaUnicaVez() {
        var cliente = cadastrar();
        cliente.pullDomainEvents();

        assertThat(cliente.pullDomainEvents()).isEmpty();
    }

    @Test
    void reconstrucaoNaoRegistraEventos() {
        var cliente = Customer.restore(id, nome, email, documento, CustomerStatus.INACTIVE, CRIACAO, DEPOIS);

        assertThat(cliente.pullDomainEvents()).isEmpty();
        assertThat(cliente.status()).isEqualTo(CustomerStatus.INACTIVE);
        assertThat(cliente.updatedAt()).isEqualTo(DEPOIS);
    }

    @Test
    void reconstrucaoRejeitaAtualizacaoAnteriorACriacao() {
        assertThatThrownBy(() -> Customer.restore(id, nome, email, documento, CustomerStatus.ACTIVE, DEPOIS, CRIACAO))
                .isInstanceOf(InvalidCustomerDataException.class)
                .extracting("field").isEqualTo("updatedAt");
    }

    @Test
    void cadastroExigeTodosOsAtributos() {
        assertThatThrownBy(() -> Customer.register(id, null, email, documento, CRIACAO))
                .isInstanceOf(NullPointerException.class).hasMessage("name");
        assertThatThrownBy(() -> Customer.register(id, nome, null, documento, CRIACAO))
                .isInstanceOf(NullPointerException.class).hasMessage("email");
        assertThatThrownBy(() -> Customer.register(id, nome, email, null, CRIACAO))
                .isInstanceOf(NullPointerException.class).hasMessage("document");
        assertThatThrownBy(() -> Customer.register(id, nome, email, documento, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Customer.restore(id, nome, email, documento, null, CRIACAO, CRIACAO))
                .isInstanceOf(NullPointerException.class).hasMessage("status");
    }

    @Test
    void renomearAtualizaNomeEDataDeAtualizacao() {
        var cliente = cadastrar();

        cliente.rename(new CustomerName("Ana Maria Souza"), DEPOIS);

        assertThat(cliente.name().value()).isEqualTo("Ana Maria Souza");
        assertThat(cliente.updatedAt()).isEqualTo(DEPOIS);
        assertThat(cliente.createdAt()).isEqualTo(CRIACAO);
    }

    @Test
    void renomearParaOMesmoNomeNaoAlteraADataDeAtualizacao() {
        var cliente = cadastrar();

        cliente.rename(new CustomerName("  Ana   Souza "), DEPOIS);

        assertThat(cliente.updatedAt()).isEqualTo(CRIACAO);
    }

    @Test
    void trocarEmailAtualizaEmailEDataDeAtualizacao() {
        var cliente = cadastrar();

        cliente.changeEmail(new EmailAddress("ana.souza@example.org"), DEPOIS);

        assertThat(cliente.email().value()).isEqualTo("ana.souza@example.org");
        assertThat(cliente.updatedAt()).isEqualTo(DEPOIS);
    }

    @Test
    void trocarParaOMesmoEmailNaoAlteraADataDeAtualizacao() {
        var cliente = cadastrar();

        cliente.changeEmail(new EmailAddress("ANA@example.com"), DEPOIS);

        assertThat(cliente.updatedAt()).isEqualTo(CRIACAO);
    }

    @Test
    void alteracoesNaoAceitamValorNulo() {
        var cliente = cadastrar();

        assertThatThrownBy(() -> cliente.rename(null, DEPOIS)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> cliente.changeEmail(null, DEPOIS)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> cliente.rename(new CustomerName("Outro Nome"), null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void dataDeAtualizacaoNaoRetrocede() {
        var cliente = cadastrar();
        cliente.rename(new CustomerName("Ana Maria"), DEPOIS);

        assertThatThrownBy(() -> cliente.changeEmail(new EmailAddress("outro@example.com"), CRIACAO))
                .isInstanceOf(InvalidCustomerDataException.class)
                .hasMessageContaining("não pode retroceder");
        assertThat(cliente.updatedAt()).isEqualTo(DEPOIS);
    }

    @Test
    void desativarMudaSituacaoEAtualizaData() {
        var cliente = cadastrar();

        cliente.deactivate(DEPOIS);

        assertThat(cliente.status()).isEqualTo(CustomerStatus.INACTIVE);
        assertThat(cliente.updatedAt()).isEqualTo(DEPOIS);
    }

    @Test
    void desativarEhIdempotente() {
        var cliente = cadastrar();
        cliente.deactivate(DEPOIS);

        cliente.deactivate(DEPOIS.plusSeconds(60));

        assertThat(cliente.updatedAt()).isEqualTo(DEPOIS);
    }

    @Test
    void clienteInativoNaoTemDadosAlterados() {
        var cliente = cadastrar();
        cliente.deactivate(DEPOIS);

        assertThatThrownBy(() -> cliente.rename(new CustomerName("Outro Nome"), DEPOIS))
                .isInstanceOf(CustomerStateException.class);
        assertThatThrownBy(() -> cliente.changeEmail(new EmailAddress("outro@example.com"), DEPOIS))
                .isInstanceOf(CustomerStateException.class);
        assertThat(cliente.name()).isEqualTo(nome);
        assertThat(cliente.email()).isEqualTo(email);
    }

    @Test
    void igualdadePeloIdentificador() {
        var cliente = cadastrar();
        var mesmoIdOutrosDados = Customer.restore(id, new CustomerName("Outro Nome"),
                new EmailAddress("outro@example.com"), new IdentityDocument("PT", "99999999"),
                CustomerStatus.INACTIVE, CRIACAO, DEPOIS);
        var outroId = Customer.register(new CustomerId(UUID.randomUUID()), nome, email, documento, CRIACAO);

        assertThat(cliente).isEqualTo(mesmoIdOutrosDados).hasSameHashCodeAs(mesmoIdOutrosDados);
        assertThat(cliente).isNotEqualTo(outroId);
        assertThat(cliente).isNotEqualTo("não é cliente");
    }

    @Test
    void toStringNaoExpoeDadosPessoais() {
        assertThat(cadastrar().toString())
                .isEqualTo("Customer[id=00000000-0000-0000-0000-000000000001, status=ACTIVE]")
                .doesNotContain("Ana", "ana@", "12345678");
    }
}
