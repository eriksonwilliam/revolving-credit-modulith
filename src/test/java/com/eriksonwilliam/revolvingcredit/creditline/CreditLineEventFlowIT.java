package com.eriksonwilliam.revolvingcredit.creditline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.eriksonwilliam.revolvingcredit.creditline.application.ApproveCreditLimit;
import com.eriksonwilliam.revolvingcredit.creditline.application.ApproveCreditLimitCommand;
import com.eriksonwilliam.revolvingcredit.creditline.application.ConcurrentCreditLineUpdateException;
import com.eriksonwilliam.revolvingcredit.creditline.domain.CreditLineStateException;
import com.eriksonwilliam.revolvingcredit.customer.CustomerRegistered;
import com.eriksonwilliam.revolvingcredit.customer.application.CreateCustomer;
import com.eriksonwilliam.revolvingcredit.customer.application.CreateCustomerCommand;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.transaction.support.TransactionTemplate;

/** Jornada da fase 1 ponta a ponta: cadastro, linha pendente por evento, aprovação e publicação. */
class CreditLineEventFlowIT extends CreditLineIntegrationTest {

    private static final String DO_CREDITLINE = "listener_id like '%CustomerRegisteredListener%'";
    // CreditLimitApproved tem um consumidor por listener (account e ApprovedLimitProbe);
    // estes testes observam a publicação do consumidor simulado.
    private static final String DA_APROVACAO = "event_type = '" + CreditLimitApproved.class.getName() + "'"
            + " and listener_id like '%ApprovedLimitProbe%'";

    @Autowired
    private CreateCustomer createCustomer;

    @Autowired
    private ApproveCreditLimit approveCreditLimit;

    @Autowired
    private ApplicationEventPublisher events;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private FailedEventPublications failedPublications;

    private UUID cadastrarClienteComLinhaPendente() {
        var cliente = createCustomer.execute(
                new CreateCustomerCommand("Ana Souza", "ana@example.com", "BR", "12345678", "dono-teste"));
        await().atMost(ESPERA).until(() -> "PENDING".equals(statusDaLinha(cliente)));
        return cliente;
    }

    private static ApproveCreditLimitCommand aprovar(UUID cliente, String valor) {
        return new ApproveCreditLimitCommand(cliente, new BigDecimal(valor), "BRL");
    }

    private Map<String, Object> publicacaoDaAprovacao() {
        return jdbc.sql("select serialized_event, status, completion_date from event_publication where "
                + DA_APROVACAO).query().singleRow();
    }

    @Test
    void cadastroDoClienteAbreLinhaPendentePorEvento() {
        var cliente = cadastrarClienteComLinhaPendente();

        await().atMost(ESPERA).untilAsserted(() -> assertThat(jdbc.sql(
                "select status from event_publication where " + DO_CREDITLINE).query(String.class).single())
                .isEqualTo("COMPLETED"));
        assertThat(count("select count(*) from credit_line where approved_limit_amount is null")).isEqualTo(1);
        assertThat(jdbc.sql("select customer_id from credit_line").query(UUID.class).single()).isEqualTo(cliente);
    }

    @Test
    void eventoEntregueMaisDeUmaVezAbreUmaUnicaLinha() {
        var evento = new CustomerRegistered(UUID.randomUUID(), Instant.parse("2026-03-01T09:30:00Z"));

        transaction.executeWithoutResult(status -> {
            events.publishEvent(evento);
            events.publishEvent(evento);
        });
        transaction.executeWithoutResult(status -> events.publishEvent(evento));

        await().atMost(ESPERA).until(() -> count("select count(*) from event_publication where "
                + DO_CREDITLINE + " and status = 'COMPLETED'") == 3);
        assertThat(count("select count(*) from credit_line")).isEqualTo(1);
        assertThat(statusDaLinha(evento.customerId())).isEqualTo("PENDING");
    }

    @Test
    void aprovacaoPublicaCreditLimitApprovedPeloRegistro() {
        var cliente = cadastrarClienteComLinhaPendente();

        var linha = approveCreditLimit.execute(aprovar(cliente, "1500"));

        var limite = Money.of(new BigDecimal("1500.00"), "BRL");
        await().atMost(ESPERA).until(() -> approvedLimitConsumer.received().size() == 1);
        var recebido = approvedLimitConsumer.received().getFirst();
        assertThat(recebido.creditLineId()).isEqualTo(linha);
        assertThat(recebido.customerId()).isEqualTo(cliente);
        assertThat(recebido.approvedLimit()).isEqualTo(limite);
        await().atMost(ESPERA).untilAsserted(() -> {
            var publicacao = publicacaoDaAprovacao();
            assertThat(publicacao.get("status")).isEqualTo("COMPLETED");
            assertThat(publicacao.get("completion_date")).isNotNull();
            assertThat((String) publicacao.get("serialized_event")).contains(cliente.toString(), "BRL", "1500.00");
        });
        assertThat(jdbc.sql("select approved_limit_amount from credit_line").query(BigDecimal.class).single())
                .isEqualTo(new BigDecimal("1500.00"));
    }

    @Test
    void aprovacaoEPublicacaoSaoGravadasNaMesmaTransacao() {
        var cliente = cadastrarClienteComLinhaPendente();
        long[] publicacoesAntesDoCommit = new long[1];

        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            approveCreditLimit.execute(aprovar(cliente, "1500"));
            publicacoesAntesDoCommit[0] = count("select count(*) from event_publication where " + DA_APROVACAO);
            throw new IllegalStateException("falha simulada na transação");
        })).hasMessage("falha simulada na transação");

        assertThat(publicacoesAntesDoCommit[0]).isEqualTo(1);
        assertThat(count("select count(*) from event_publication where " + DA_APROVACAO)).isZero();
        assertThat(statusDaLinha(cliente)).isEqualTo("PENDING");
        assertThat(approvedLimitConsumer.received()).isEmpty();
    }

    @Test
    void falhaDoConsumidorMantemAAprovacaoEPermiteReenvio() {
        var cliente = cadastrarClienteComLinhaPendente();
        approvedLimitConsumer.failing(true);

        approveCreditLimit.execute(aprovar(cliente, "1500"));

        await().atMost(ESPERA).untilAsserted(() -> assertThat(publicacaoDaAprovacao().get("status"))
                .isEqualTo("FAILED"));
        assertThat(statusDaLinha(cliente)).isEqualTo("APPROVED");

        approvedLimitConsumer.failing(false);
        failedPublications.resubmit(ResubmissionOptions.defaults());

        // O reenvio desserializa o evento do registro: Money precisa voltar igual.
        await().atMost(ESPERA).until(() -> approvedLimitConsumer.received().size() == 1);
        assertThat(approvedLimitConsumer.received().getFirst().approvedLimit())
                .isEqualTo(Money.of(new BigDecimal("1500"), "BRL"));
        await().atMost(ESPERA).untilAsserted(() -> assertThat(publicacaoDaAprovacao().get("status"))
                .isEqualTo("COMPLETED"));
    }

    @Test
    void aprovacoesSimultaneasGeramUmaUnicaAprovacaoEUmUnicoEvento() throws Exception {
        var cliente = cadastrarClienteComLinhaPendente();
        var largada = new CountDownLatch(1);
        var valores = List.of("1000", "2000", "3000", "4000");
        var resultados = new ArrayList<Future<UUID>>();

        try (var executor = Executors.newFixedThreadPool(valores.size())) {
            for (var valor : valores) {
                Callable<UUID> tentativa = () -> {
                    largada.await();
                    return approveCreditLimit.execute(aprovar(cliente, valor));
                };
                resultados.add(executor.submit(tentativa));
            }
            largada.countDown();

            int sucessos = 0;
            for (var resultado : resultados) {
                try {
                    resultado.get();
                    sucessos++;
                } catch (ExecutionException falha) {
                    assertThat(falha.getCause()).isInstanceOfAny(
                            CreditLineStateException.class, ConcurrentCreditLineUpdateException.class);
                }
            }
            assertThat(sucessos).isEqualTo(1);
        }

        await().atMost(ESPERA).until(() -> approvedLimitConsumer.received().size() == 1);
        assertThat(count("select count(*) from event_publication where " + DA_APROVACAO)).isEqualTo(1);
        var gravado = jdbc.sql("select approved_limit_amount from credit_line").query(BigDecimal.class).single();
        assertThat(approvedLimitConsumer.received().getFirst().approvedLimit().amount()).isEqualTo(gravado);
    }
}
