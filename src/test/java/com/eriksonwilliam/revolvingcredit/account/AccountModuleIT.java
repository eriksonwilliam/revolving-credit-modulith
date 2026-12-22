package com.eriksonwilliam.revolvingcredit.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.OwnerAuthorizationTestConfiguration;
import com.eriksonwilliam.revolvingcredit.TestcontainersConfiguration;
import com.eriksonwilliam.revolvingcredit.creditline.CreditLimitApproved;
import com.eriksonwilliam.revolvingcredit.creditline.application.ApproveCreditLimit;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DuplicateKeyException;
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
@Import({TestcontainersConfiguration.class, OwnerAuthorizationTestConfiguration.class})
@ActiveProfiles("test")
class AccountModuleIT {

    @Autowired
    private AccountLimits accountLimits;

    @Autowired
    private AccountBilling accountBilling;

    @Autowired
    private AccountPayments accountPayments;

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
    void reservaDuplicadaComMesmoIdEValorDiferenteReverteAtualizacaoDaConta(Scenario scenario) {
        var evento = aprovacao("1000");
        scenario.publish(evento).andWaitForStateChange(() -> conta(evento.customerId()));
        var reservationId = UUID.randomUUID();
        var original = new LimitReservation(reservationId, evento.customerId(), Money.of(new BigDecimal("100"), "BRL"));
        var duplicada = new LimitReservation(reservationId, evento.customerId(), Money.of(new BigDecimal("200"), "BRL"));
        transaction.executeWithoutResult(status -> accountLimits.reserve(original));

        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> accountLimits.reserve(duplicada)))
                .isInstanceOf(DuplicateKeyException.class);

        assertThat(conta(evento.customerId()).get("reserved_amount")).isEqualTo(new BigDecimal("100.00"));
        assertThat(jdbc.sql("select count(*) from account_limit_reservation where id = :id")
                .param("id", reservationId).query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("select amount from account_limit_reservation where id = :id")
                .param("id", reservationId).query(BigDecimal.class).single())
                .isEqualTo(new BigDecimal("100.00"));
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

    @Test
    void faturamentoPelaPortaPublicaMoveAsReservasDoCicloParaOSaldo(Scenario scenario) {
        var evento = aprovacao("1000");
        scenario.publish(evento).andWaitForStateChange(() -> conta(evento.customerId()));
        var primeira = reservar(evento.customerId(), "100");
        var segunda = reservar(evento.customerId(), "250.50");
        var corte = Instant.now().truncatedTo(ChronoUnit.MICROS).plusMillis(1);
        aguardarPassar(corte);
        var depoisDoCorte = reservar(evento.customerId(), "30");

        var faturado = transaction.execute(status -> accountBilling.bill(evento.customerId(), corte));

        assertThat(faturado.total()).isEqualTo(Money.of(new BigDecimal("350.50"), "BRL"));
        assertThat(faturado.cycleEnd()).isEqualTo(corte);
        assertThat(faturado.reservations()).extracting(BilledReservation::reservationId)
                .containsExactly(primeira.reservationId(), segunda.reservationId());
        var conta = conta(evento.customerId());
        assertThat(conta.get("outstanding_balance")).isEqualTo(new BigDecimal("350.50"));
        assertThat(conta.get("reserved_amount")).isEqualTo(new BigDecimal("30.00"));
        assertThat(cortesDasReservas(evento.customerId())).containsExactly(
                corte.toString(), corte.toString(), "aberta");

        assertThatThrownBy(() -> transaction.execute(status -> accountBilling.bill(evento.customerId(), corte)))
                .isInstanceOf(CycleAlreadyBilledException.class);
        var proximo = transaction.execute(status ->
                accountBilling.bill(evento.customerId(), Instant.now().truncatedTo(ChronoUnit.MICROS)));
        assertThat(proximo.reservations()).extracting(BilledReservation::reservationId)
                .containsExactly(depoisDoCorte.reservationId());
        assertThat(conta(evento.customerId()).get("reserved_amount")).isEqualTo(new BigDecimal("0.00"));
    }

    @Test
    void faturamentoForaDeTransacaoEhRejeitado() {
        assertThatThrownBy(() -> accountBilling.bill(UUID.randomUUID(), Instant.now()))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void faturamentoSemContaEhRecusado() {
        assertThatThrownBy(() -> transaction.execute(status -> accountBilling.bill(UUID.randomUUID(), Instant.now())))
                .isInstanceOf(AccountNotFoundException.class);
    }

    private LimitReservation reservar(UUID cliente, String valor) {
        var reserva = new LimitReservation(UUID.randomUUID(), cliente, Money.of(new BigDecimal(valor), "BRL"));
        transaction.executeWithoutResult(status -> accountLimits.reserve(reserva));
        return reserva;
    }

    private static void aguardarPassar(Instant instante) {
        while (!Instant.now().isAfter(instante)) {
            Thread.onSpinWait();
        }
    }

    private List<String> cortesDasReservas(UUID cliente) {
        return jdbc.sql("""
                        select r.billed_cycle_end from account_limit_reservation r
                        join account a on a.id = r.account_id
                        where a.customer_id = :cliente order by r.created_at""")
                .param("cliente", cliente)
                .query((row, n) -> row.getTimestamp(1) == null ? "aberta" : row.getTimestamp(1).toInstant().toString())
                .list();
    }

    @Test
    void pagamentoPelaPortaPublicaBaixaOSaldoELiberaLimite(Scenario scenario) {
        var evento = aprovacao("1000");
        scenario.publish(evento).andWaitForStateChange(() -> conta(evento.customerId()));
        reservar(evento.customerId(), "400");
        var corte = Instant.now().truncatedTo(ChronoUnit.MICROS).plusMillis(1);
        aguardarPassar(corte);
        transaction.execute(status -> accountBilling.bill(evento.customerId(), corte));
        var pagamento = new BalancePayment(UUID.randomUUID(), evento.customerId(),
                Money.of(new BigDecimal("150"), "BRL"));

        transaction.executeWithoutResult(status -> accountPayments.applyPayment(pagamento));

        assertThat(conta(evento.customerId()).get("outstanding_balance")).isEqualTo(new BigDecimal("250.00"));
        assertThat(jdbc.sql("select amount from account_payment where id = :id")
                .param("id", pagamento.paymentId()).query(BigDecimal.class).single())
                .isEqualTo(new BigDecimal("150.00"));
        // Mesmo pagamento aplicado de novo: a chave primária impede a segunda baixa.
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> accountPayments.applyPayment(pagamento)))
                .isInstanceOf(DuplicateKeyException.class);
        assertThat(conta(evento.customerId()).get("outstanding_balance")).isEqualTo(new BigDecimal("250.00"));
    }

    @Test
    void pagamentoForaDeTransacaoEhRejeitado() {
        var pagamento = new BalancePayment(UUID.randomUUID(), UUID.randomUUID(), Money.of(BigDecimal.ONE, "BRL"));

        assertThatThrownBy(() -> accountPayments.applyPayment(pagamento))
                .isInstanceOf(IllegalTransactionStateException.class);
    }
}
