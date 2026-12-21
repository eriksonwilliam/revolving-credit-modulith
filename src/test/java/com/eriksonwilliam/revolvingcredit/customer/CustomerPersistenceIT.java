package com.eriksonwilliam.revolvingcredit.customer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.customer.application.CreateCustomer;
import com.eriksonwilliam.revolvingcredit.customer.application.CreateCustomerCommand;
import com.eriksonwilliam.revolvingcredit.customer.application.CustomerNotFoundException;
import com.eriksonwilliam.revolvingcredit.customer.application.DuplicateCustomerException;
import com.eriksonwilliam.revolvingcredit.customer.application.FindCustomer;
import com.eriksonwilliam.revolvingcredit.customer.domain.InvalidCustomerDataException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

class CustomerPersistenceIT extends CustomerIntegrationTest {

    @Autowired
    private CreateCustomer createCustomer;

    @Autowired
    private FindCustomer findCustomer;

    @Test
    void criaEConsultaOClienteNoPostgres() {
        var antes = Instant.now();

        var id = createCustomer.execute(new CreateCustomerCommand(" Ana  Souza ", "Ana@Example.com", "br", "123.456.78",
                "dono-teste"));
        var cliente = findCustomer.byId(id);

        assertThat(cliente.id()).isEqualTo(id);
        assertThat(cliente.name()).isEqualTo("Ana Souza");
        assertThat(cliente.email()).isEqualTo("ana@example.com");
        assertThat(cliente.documentCountry()).isEqualTo("BR");
        assertThat(cliente.documentNumber()).isEqualTo("12345678");
        assertThat(cliente.status()).isEqualTo("ACTIVE");
        assertThat(cliente.createdAt()).isAfterOrEqualTo(antes.minusMillis(1)).isEqualTo(cliente.updatedAt());
        assertThat(jdbc.sql("select owner_subject from customer where id = :id")
                .param("id", id)
                .query(String.class)
                .single()).isEqualTo("dono-teste");
    }

    @Test
    void instanteGravadoVoltaIdenticoDoBanco() {
        var id = createCustomer.execute(new CreateCustomerCommand("Ana Souza", "ana@example.com", "BR", "12345678",
                "dono-teste"));

        var lidoDuasVezes = findCustomer.byId(id);

        assertThat(findCustomer.byId(id)).isEqualTo(lidoDuasVezes);
        assertThat(lidoDuasVezes.createdAt().getNano() % 1_000).isZero();
    }

    @Test
    void clienteInexistente() {
        assertThatThrownBy(() -> findCustomer.byId(UUID.randomUUID()))
                .isInstanceOf(CustomerNotFoundException.class);
    }

    @Test
    void emailDuplicadoEhRejeitadoPelaConstraintSemGravarNada() {
        createCustomer.execute(new CreateCustomerCommand("Ana Souza", "ana@example.com", "BR", "12345678",
                "dono-teste"));

        assertThatThrownBy(() -> createCustomer.execute(
                new CreateCustomerCommand("Outra Pessoa", "ANA@EXAMPLE.COM", "BR", "87654321", "outro-dono")))
                .isInstanceOf(DuplicateCustomerException.class);

        assertThat(count("select count(*) from customer")).isEqualTo(1);
        // Só as publicações do primeiro cadastro: uma por listener (ConsumerProbe e creditline).
        assertThat(count("select count(*) from event_publication")).isEqualTo(2);
    }

    @Test
    void documentoDuplicadoEhRejeitadoPelaConstraintSemGravarNada() {
        createCustomer.execute(new CreateCustomerCommand("Ana Souza", "ana@example.com", "BR", "12345678",
                "dono-teste"));

        assertThatThrownBy(() -> createCustomer.execute(
                new CreateCustomerCommand("Outra Pessoa", "outra@example.com", "br", "1234-5678", "outro-dono")))
                .isInstanceOf(DuplicateCustomerException.class);

        assertThat(count("select count(*) from customer")).isEqualTo(1);
    }

    @Test
    void mesmoNumeroDeDocumentoEmOutroPaisEhPermitido() {
        createCustomer.execute(new CreateCustomerCommand("Ana Souza", "ana@example.com", "BR", "12345678",
                "dono-teste"));
        createCustomer.execute(new CreateCustomerCommand("Ana Souza", "ana.pt@example.com", "PT", "12345678",
                "outro-dono"));

        assertThat(count("select count(*) from customer")).isEqualTo(2);
    }

    @Test
    void dadoInvalidoNaoChegaAoBanco() {
        assertThatThrownBy(() -> createCustomer.execute(
                new CreateCustomerCommand("Ana Souza", "invalido", "BR", "12345678", "dono-teste")))
                .isInstanceOf(InvalidCustomerDataException.class);

        assertThat(count("select count(*) from customer")).isZero();
        assertThat(count("select count(*) from event_publication")).isZero();
    }

    @ParameterizedTest
    @CsvSource({
            "Ana@example.com, BR, 12345678, ACTIVE, 0",
            "ana@example.com, br, 12345678, ACTIVE, 0",
            "ana@example.com, BR, 123-456, ACTIVE, 0",
            "ana@example.com, BR, 12345678, BLOCKED, 0",
            "ana@example.com, BR, 12345678, ACTIVE, -1"})
    void constraintsDoBancoBarramDadoForaDoFormatoMesmoForaDaAplicacao(
            String email, String pais, String numero, String situacao, long deslocamentoAtualizacao) {
        var criacao = Instant.parse("2026-01-01T00:00:00Z");

        assertThatThrownBy(() -> jdbc.sql("""
                insert into customer
                    (id, name, email, document_country, document_number, status, created_at, updated_at, owner_subject)
                values (:id, 'Ana', :email, :pais, :numero, :situacao, :criacao, :atualizacao, 'dono-teste')
                """)
                .param("id", UUID.randomUUID())
                .param("email", email)
                .param("pais", pais)
                .param("numero", numero)
                .param("situacao", situacao)
                .param("criacao", Timestamp.from(criacao))
                .param("atualizacao", Timestamp.from(criacao.plusSeconds(deslocamentoAtualizacao)))
                .update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
