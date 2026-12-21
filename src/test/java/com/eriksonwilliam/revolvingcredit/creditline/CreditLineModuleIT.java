package com.eriksonwilliam.revolvingcredit.creditline;

import static org.assertj.core.api.Assertions.assertThat;

import com.eriksonwilliam.revolvingcredit.OwnerAuthorizationTestConfiguration;
import com.eriksonwilliam.revolvingcredit.TestcontainersConfiguration;
import com.eriksonwilliam.revolvingcredit.creditline.application.ApproveCreditLimit;
import com.eriksonwilliam.revolvingcredit.creditline.application.ApproveCreditLimitCommand;
import com.eriksonwilliam.revolvingcredit.customer.CustomerRegistered;
import com.eriksonwilliam.revolvingcredit.customer.application.CreateCustomer;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.ActiveProfiles;

/**
 * Teste de módulo: sobe só o {@code creditline} (modo standalone), sem nenhum
 * bean do {@code customer}. O evento {@link CustomerRegistered} é publicado
 * diretamente, como faria o módulo dono: prova que o creditline funciona apenas
 * com a API pública do customer.
 */
@ApplicationModuleTest
@Import({TestcontainersConfiguration.class, OwnerAuthorizationTestConfiguration.class})
@ActiveProfiles("test")
class CreditLineModuleIT {

    @Autowired
    private ApproveCreditLimit approveCreditLimit;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private ApplicationContext context;

    private String statusDaLinha(UUID cliente) {
        return jdbc.sql("select status from credit_line where customer_id = :cliente")
                .param("cliente", cliente)
                .query(String.class)
                .optional()
                .orElse(null);
    }

    @Test
    void sobeSemOsBeansDoCustomer() {
        assertThat(context.getBeanNamesForType(CreateCustomer.class)).isEmpty();
    }

    @Test
    void customerRegisteredAbreLinhaEAprovacaoPublicaCreditLimitApproved(Scenario scenario) {
        var cliente = UUID.randomUUID();

        scenario.publish(new CustomerRegistered(cliente, Instant.now()))
                .andWaitForStateChange(() -> statusDaLinha(cliente))
                .andVerify(status -> assertThat(status).isEqualTo("PENDING"));

        scenario.stimulate(() -> approveCreditLimit.execute(
                        new ApproveCreditLimitCommand(cliente, new BigDecimal("750.5"), "EUR")))
                .andWaitForEventOfType(CreditLimitApproved.class)
                .matchingMappedValue(CreditLimitApproved::customerId, cliente)
                .toArriveAndVerify(evento -> {
                    assertThat(evento.approvedLimit()).isEqualTo(Money.of(new BigDecimal("750.50"), "EUR"));
                    assertThat(evento.version()).isEqualTo(CreditLimitApproved.CURRENT_VERSION);
                });
        assertThat(statusDaLinha(cliente)).isEqualTo("APPROVED");
    }

    @Test
    void customerRegisteredRepetidoNaoDuplicaALinha(Scenario scenario) {
        var evento = new CustomerRegistered(UUID.randomUUID(), Instant.now());

        scenario.publish(evento)
                .andWaitForStateChange(() -> statusDaLinha(evento.customerId()));
        scenario.publish(evento)
                .andWaitForStateChange(() -> jdbc.sql("select count(*) from event_publication "
                                + "where serialized_event like :id and completion_date is not null")
                        .param("id", "%" + evento.customerId() + "%")
                        .query(Long.class).single() == 2);

        assertThat(jdbc.sql("select count(*) from credit_line where customer_id = :cliente")
                .param("cliente", evento.customerId())
                .query(Long.class).single()).isEqualTo(1);
    }
}
