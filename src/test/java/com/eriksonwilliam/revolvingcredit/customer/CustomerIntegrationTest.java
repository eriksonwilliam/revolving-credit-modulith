package com.eriksonwilliam.revolvingcredit.customer;

import static org.awaitility.Awaitility.await;

import com.eriksonwilliam.revolvingcredit.TestJwtSupport;
import com.eriksonwilliam.revolvingcredit.TestcontainersConfiguration;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Base dos testes de integração do módulo: mesma configuração para que o
 * contexto (e o container PostgreSQL) seja compartilhado entre as classes.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, CustomerTestConfiguration.class})
@ActiveProfiles("test")
abstract class CustomerIntegrationTest {

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) {
        TestJwtSupport.register(registry);
    }

    @Autowired
    protected JdbcClient jdbc;

    @Autowired
    protected ConsumerProbe consumer;

    @Autowired
    protected PublicationFailureProbe publicationFailure;

    @BeforeEach
    void isolarDados() {
        // Nenhum listener assíncrono de um teste anterior pode estar em andamento.
        await().atMost(Duration.ofSeconds(10)).until(() -> count(
                "select count(*) from event_publication where completion_date is null and status <> 'FAILED'") == 0);
        jdbc.sql("delete from event_publication").update();
        // O creditline abre uma linha para cada cliente cadastrado; limpar só a
        // tabela customer deixaria linhas órfãs de um teste para o outro.
        jdbc.sql("delete from credit_line").update();
        jdbc.sql("delete from customer").update();
        consumer.reset();
        publicationFailure.failing = false;
    }

    protected long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }
}
