package com.eriksonwilliam.revolvingcredit.creditline;

import static org.awaitility.Awaitility.await;

import com.eriksonwilliam.revolvingcredit.TestJwtSupport;
import com.eriksonwilliam.revolvingcredit.TestcontainersConfiguration;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Base dos testes de integração do módulo: aplicação inteira (customer incluído)
 * contra PostgreSQL real, com a mesma configuração para que o contexto seja
 * compartilhado entre as classes.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, CreditLineTestConfiguration.class})
@ActiveProfiles("test")
public abstract class CreditLineIntegrationTest {

    protected static final Duration ESPERA = Duration.ofSeconds(10);

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) {
        TestJwtSupport.register(registry);
    }

    @Autowired
    protected JdbcClient jdbc;

    @Autowired
    protected ApprovedLimitProbe approvedLimitConsumer;

    @BeforeEach
    void isolarDados() {
        await().atMost(ESPERA).until(() -> count(
                "select count(*) from event_publication where completion_date is null and status <> 'FAILED'") == 0);
        jdbc.sql("delete from event_publication").update();
        jdbc.sql("delete from notification").update();
        // A aprovação abre uma conta no account; limpar só o creditline deixaria
        // contas órfãs de um teste para o outro.
        jdbc.sql("delete from account_limit_reservation").update();
        jdbc.sql("delete from account_payment").update();
        jdbc.sql("delete from account").update();
        jdbc.sql("delete from credit_line").update();
        jdbc.sql("delete from customer").update();
        approvedLimitConsumer.reset();
    }

    protected long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    protected String statusDaLinha(UUID customerId) {
        return jdbc.sql("select status from credit_line where customer_id = :customerId")
                .param("customerId", customerId)
                .query(String.class)
                .optional()
                .orElse(null);
    }
}
