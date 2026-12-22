package com.eriksonwilliam.revolvingcredit.customer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.eriksonwilliam.revolvingcredit.RevolvingCreditApplication;
import com.eriksonwilliam.revolvingcredit.TestJwtSupport;
import com.eriksonwilliam.revolvingcredit.TestcontainersConfiguration;
import com.eriksonwilliam.revolvingcredit.customer.application.CreateCustomer;
import com.eriksonwilliam.revolvingcredit.customer.application.CreateCustomerCommand;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Reinicialização com publicação pendente. Sobe a aplicação real três vezes
 * contra o mesmo banco, como um processo que cai e volta.
 */
@Testcontainers
class CustomerEventRecoveryIT {

    private static final Duration ESPERA = Duration.ofSeconds(15);

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestcontainersConfiguration.POSTGRES_IMAGE);

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer(TestcontainersConfiguration.KAFKA_IMAGE);

    private static ConfigurableApplicationContext iniciar(boolean republicarAoSubir) {
        return new SpringApplicationBuilder(RevolvingCreditApplication.class, RestartProbe.class)
                .run("--spring.profiles.active=test",
                        "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                        "--spring.datasource.username=" + POSTGRES.getUsername(),
                        "--spring.datasource.password=" + POSTGRES.getPassword(),
                        "--spring.kafka.bootstrap-servers=" + KAFKA.getBootstrapServers(),
                        "--server.port=0",
                        "--app.security.issuer-uri=" + TestJwtSupport.ISSUER,
                        "--app.security.jwk-set-uri=" + TestJwtSupport.JWKS_URI,
                        "--spring.modulith.events.republish-outstanding-events-on-restart=" + republicarAoSubir);
    }

    private static String situacao(ConfigurableApplicationContext contexto, UUID clienteId) {
        return contexto.getBean(JdbcClient.class)
                .sql("select status from event_publication where serialized_event like :id"
                        + " and listener_id like '%RestartProbe%'")
                .param("id", "%" + clienteId + "%")
                .query(String.class)
                .single();
    }

    @Test
    void publicacaoPendenteEhEntregueQuandoAAplicacaoVoltaComReenvioHabilitado() {
        UUID clienteId;
        RestartProbe.failing = true;
        try (var primeiraExecucao = iniciar(false)) {
            clienteId = primeiraExecucao.getBean(CreateCustomer.class)
                    .execute(new CreateCustomerCommand("Ana Souza", "ana@example.com", "BR", "12345678",
                            "dono-teste"));
            await().atMost(ESPERA).until(() -> "FAILED".equals(situacao(primeiraExecucao, clienteId)));
        }

        RestartProbe.failing = false;
        try (var semReenvio = iniciar(false)) {
            await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(3))
                    .until(() -> "FAILED".equals(situacao(semReenvio, clienteId)));
            assertThat(RestartProbe.RECEIVED).doesNotContain(clienteId);
        }

        try (var comReenvio = iniciar(true)) {
            await().atMost(ESPERA).until(() -> RestartProbe.RECEIVED.contains(clienteId));
            await().atMost(ESPERA).until(() -> "COMPLETED".equals(situacao(comReenvio, clienteId)));
        }
    }
}
