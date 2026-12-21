package com.eriksonwilliam.revolvingcredit.customer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.eriksonwilliam.revolvingcredit.customer.application.CreateCustomer;
import com.eriksonwilliam.revolvingcredit.customer.application.CreateCustomerCommand;
import com.eriksonwilliam.revolvingcredit.customer.application.DuplicateCustomerException;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.transaction.support.TransactionTemplate;

class CustomerEventPublicationIT extends CustomerIntegrationTest {

    private static final Duration ESPERA = Duration.ofSeconds(10);

    @Autowired
    private CreateCustomer createCustomer;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private FailedEventPublications failedPublications;

    private UUID criarAna() {
        return createCustomer.execute(new CreateCustomerCommand("Ana Souza", "ana@example.com", "BR", "12345678",
                "dono-teste"));
    }

    // Cada cadastro gera uma publicação por listener (ConsumerProbe e o creditline);
    // estes testes observam a do consumidor simulado.
    private static final String DO_CONSUMIDOR = " where listener_id like '%ConsumerProbe%'";

    private Map<String, Object> publicacaoUnica() {
        return jdbc.sql("select event_type, serialized_event, status, completion_date, completion_attempts "
                + "from event_publication" + DO_CONSUMIDOR).query().singleRow();
    }

    @Test
    void criacaoRegistraPublicacaoQueEhConcluidaPeloConsumidor() {
        var id = criarAna();

        await().atMost(ESPERA).until(() -> consumer.hasReceived(id));
        await().atMost(ESPERA).untilAsserted(() -> {
            var publicacao = publicacaoUnica();
            assertThat(publicacao.get("event_type")).isEqualTo(CustomerRegistered.class.getName());
            assertThat(publicacao.get("status")).isEqualTo("COMPLETED");
            assertThat(publicacao.get("completion_date")).isNotNull();
        });
    }

    @Test
    void eventoSerializadoNoRegistroNaoContemDadosPessoais() {
        var id = criarAna();
        await().atMost(ESPERA).until(() -> consumer.hasReceived(id));

        var serializado = (String) publicacaoUnica().get("serialized_event");

        assertThat(serializado).contains(id.toString(), "\"version\":1")
                .doesNotContain("ana@example.com", "Ana", "12345678");
    }

    @Test
    void publicacaoEhGravadaNaMesmaTransacaoDoCliente() {
        long[] publicacoesAntesDoCommit = new long[1];

        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            criarAna();
            publicacoesAntesDoCommit[0] = count("select count(*) from event_publication" + DO_CONSUMIDOR);
            throw new IllegalStateException("falha simulada na transação");
        })).hasMessage("falha simulada na transação");

        assertThat(publicacoesAntesDoCommit[0]).isEqualTo(1);
        assertThat(count("select count(*) from event_publication")).isZero();
        assertThat(count("select count(*) from customer")).isZero();
        assertThat(consumer.receivedNothing()).isTrue();
    }

    @Test
    void falhaDuranteAPublicacaoDesfazOCadastro() {
        publicationFailure.failing = true;

        assertThatThrownBy(this::criarAna).hasMessage("falha simulada durante a publicação");

        assertThat(count("select count(*) from customer")).isZero();
        assertThat(count("select count(*) from event_publication")).isZero();
    }

    @Test
    void falhaAoPersistirNaoRegistraPublicacao() {
        var primeiro = criarAna();
        await().atMost(ESPERA).until(() -> consumer.hasReceived(primeiro));

        assertThatThrownBy(this::criarAna).isInstanceOf(DuplicateCustomerException.class);

        assertThat(count("select count(*) from event_publication" + DO_CONSUMIDOR)).isEqualTo(1);
    }

    @Test
    void falhaDoConsumidorMantemOClienteEDeixaAPublicacaoParaReenvio() {
        consumer.failing(true);

        var id = criarAna();

        await().atMost(ESPERA).untilAsserted(() -> assertThat(publicacaoUnica().get("status")).isEqualTo("FAILED"));
        assertThat(publicacaoUnica().get("completion_date")).isNull();
        assertThat(count("select count(*) from customer")).isEqualTo(1);
        assertThat(consumer.hasReceived(id)).isFalse();

        consumer.failing(false);
        failedPublications.resubmit(ResubmissionOptions.defaults());

        await().atMost(ESPERA).until(() -> consumer.hasReceived(id));
        await().atMost(ESPERA).untilAsserted(() -> {
            var publicacao = publicacaoUnica();
            assertThat(publicacao.get("status")).isEqualTo("COMPLETED");
            assertThat(publicacao.get("completion_date")).isNotNull();
        });
    }
}
