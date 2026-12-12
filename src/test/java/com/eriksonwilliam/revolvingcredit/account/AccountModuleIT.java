package com.eriksonwilliam.revolvingcredit.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.TestcontainersConfiguration;
import com.eriksonwilliam.revolvingcredit.creditline.CreditLimitApproved;
import com.eriksonwilliam.revolvingcredit.creditline.application.ApproveCreditLimit;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Teste de módulo: sobe só o {@code account} (modo standalone), sem beans do
 * {@code creditline} nem do {@code purchase}. {@link CreditLimitApproved} é
 * publicado diretamente, como faria o módulo dono.
 */
@ApplicationModuleTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class AccountModuleIT {

    @Autowired
    private AccountLimits accountLimits;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private ApplicationContext context;

    private static CreditLimitApproved aprovacao(String limite) {
        return new CreditLimitApproved(UUID.randomUUID(), UUID.randomUUID(),
                Money.of(new BigDecimal(limite), "BRL"), Instant.now());
    }

    private Map<String, Object> conta(UUID cliente) {
        return jdbc.sql("select total_limit, outstanding_balance, reserved_amount, currency from account "
                        + "where customer_id = :cliente")
                .param("cliente", cliente)
                .query().listOfRows().stream().findFirst().orElse(null);
    }

    private long contas(UUID cliente) {
        return jdbc.sql("select count(*) from account where customer_id = :cliente")
                .param("cliente", cliente).query(Long.class).single();
    }

    @Test
    void sobeSemOsBeansDoCreditline() {
        assertThat(context.getBeanNamesForType(ApproveCreditLimit.class)).isEmpty();
    }

    @Test
    void creditLimitApprovedAbreContaComOLimiteSemSaldoNemReserva(Scenario scenario) {
        var evento = aprovacao("1000");

        scenario.publish(evento)
                .andWaitForStateChange(() -> conta(evento.customerId()))
                .andVerify(conta -> {
                    assertThat(conta.get("total_limit")).isEqualTo(new BigDecimal("1000.00"));
                    assertThat(conta.get("outstanding_balance")).isEqualTo(new BigDecimal("0.00"));
                    assertThat(conta.get("reserved_amount")).isEqualTo(new BigDecimal("0.00"));
                    assertThat(conta.get("currency")).isEqualTo("BRL");
                });
    }

    @Test
    void creditLimitApprovedReentregueNaoAbreSegundaConta(Scenario scenario) {
        var evento = aprovacao("1000");

        scenario.publish(evento).andWaitForStateChange(() -> conta(evento.customerId()));
        scenario.publish(evento).andWaitForStateChange(() -> jdbc.sql("select count(*) from event_publication "
                        + "where serialized_event like :id and completion_date is not null")
                .param("id", "%" + evento.creditLineId() + "%")
                .query(Long.class).single() == 2);

        assertThat(contas(evento.customerId())).isEqualTo(1);
    }

    @Test
    void reservaPelaPortaPublicaDentroDeTransacao(Scenario scenario) {
        var evento = aprovacao("1000");
        scenario.publish(evento).andWaitForStateChange(() -> conta(evento.customerId()));
        var reserva = new LimitReservation(UUID.randomUUID(), evento.customerId(),
                Money.of(new BigDecimal("250"), "BRL"));

        transaction.executeWithoutResult(status -> accountLimits.reserve(reserva));

        assertThat(conta(evento.customerId()).get("reserved_amount")).isEqualTo(new BigDecimal("250.00"));
        assertThat(jdbc.sql("select amount from account_limit_reservation where id = :id")
                .param("id", reserva.reservationId()).query(BigDecimal.class).single())
                .isEqualTo(new BigDecimal("250.00"));
    }

    @Test
    void reservaForaDeTransacaoEhRejeitada() {
        var reserva = new LimitReservation(UUID.randomUUID(), UUID.randomUUID(), Money.of(BigDecimal.ONE, "BRL"));

        assertThatThrownBy(() -> accountLimits.reserve(reserva)).isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void reservaSemContaEhRecusada() {
        var reserva = new LimitReservation(UUID.randomUUID(), UUID.randomUUID(), Money.of(BigDecimal.ONE, "BRL"));

        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> accountLimits.reserve(reserva)))
                .isInstanceOf(AccountNotFoundException.class);
    }
}
