package com.eriksonwilliam.revolvingcredit.account.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.account.AccountNotFoundException;
import com.eriksonwilliam.revolvingcredit.account.BalancePayment;
import com.eriksonwilliam.revolvingcredit.account.PaymentExceedsOutstandingBalanceException;
import com.eriksonwilliam.revolvingcredit.account.domain.AppliedPayment;
import com.eriksonwilliam.revolvingcredit.account.BilledCycle;
import com.eriksonwilliam.revolvingcredit.account.BilledReservation;
import com.eriksonwilliam.revolvingcredit.account.CycleAlreadyBilledException;
import com.eriksonwilliam.revolvingcredit.account.InsufficientAvailableLimitException;
import com.eriksonwilliam.revolvingcredit.account.LimitReservation;
import com.eriksonwilliam.revolvingcredit.account.domain.AccountId;
import com.eriksonwilliam.revolvingcredit.account.domain.Reservation;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class AccountUseCasesTest {

    private static final Instant AGORA = Instant.parse("2026-03-01T09:30:00Z");
    private static final UUID CLIENTE = new UUID(0, 99);
    private static final UUID LINHA = new UUID(0, 77);
    private static final Money LIMITE = Money.of(new BigDecimal("1000"), "BRL");

    private final InMemoryAccountRepository repository = new InMemoryAccountRepository();
    private final AtomicInteger sequencia = new AtomicInteger();
    private final Clock relogio = Clock.fixed(AGORA, ZoneOffset.UTC);
    private final OpenAccount openAccount = new OpenAccount(
            repository, () -> new AccountId(new UUID(0, sequencia.incrementAndGet())), relogio);
    private final ReserveLimit reserveLimit = new ReserveLimit(repository, relogio);
    private final BillCycle billCycle = new BillCycle(repository, relogio);
    private final ApplyPayment applyPayment = new ApplyPayment(repository, relogio);

    private static Money brl(String valor) {
        return Money.of(new BigDecimal(valor), "BRL");
    }

    @Test
    void abreContaComOLimiteAprovado() {
        assertThat(openAccount.execute(CLIENTE, LINHA, LIMITE)).isTrue();

        var conta = repository.byCustomer.get(CLIENTE);
        assertThat(conta.id()).isEqualTo(new AccountId(new UUID(0, 1)));
        assertThat(conta.creditLineId()).isEqualTo(LINHA);
        assertThat(conta.available()).isEqualTo(LIMITE);
        assertThat(conta.createdAt()).isEqualTo(AGORA);
    }

    @Test
    void reentregaDaAprovacaoNaoAbreSegundaConta() {
        openAccount.execute(CLIENTE, LINHA, LIMITE);

        for (int entrega = 0; entrega < 3; entrega++) {
            assertThat(openAccount.execute(CLIENTE, LINHA, LIMITE)).isFalse();
        }
        assertThat(openAccount.execute(CLIENTE, new UUID(0, 78), LIMITE)).isFalse();
        assertThat(openAccount.execute(new UUID(0, 100), LINHA, LIMITE)).isFalse();

        assertThat(repository.byCustomer).hasSize(1);
    }

    @Test
    void reservaGravaContaEReserva() {
        openAccount.execute(CLIENTE, LINHA, LIMITE);
        var compra = UUID.randomUUID();

        reserveLimit.reserve(new LimitReservation(compra, CLIENTE, brl("400")));

        assertThat(repository.byCustomer.get(CLIENTE).reserved()).isEqualTo(brl("400"));
        assertThat(repository.reservations)
                .containsExactly(new Reservation(compra, new AccountId(new UUID(0, 1)), brl("400"), AGORA));
    }

    @Test
    void reservaSemContaEhRecusada() {
        assertThatThrownBy(() -> reserveLimit.reserve(new LimitReservation(UUID.randomUUID(), CLIENTE, brl("1"))))
                .isInstanceOf(AccountNotFoundException.class)
                .hasMessageContaining(CLIENTE.toString());
        assertThat(repository.reservations).isEmpty();
    }

    @Test
    void reservaAcimaDoDisponivelNaoGravaNada() {
        openAccount.execute(CLIENTE, LINHA, LIMITE);

        assertThatThrownBy(() -> reserveLimit.reserve(
                new LimitReservation(UUID.randomUUID(), CLIENTE, brl("1000.01"))))
                .isInstanceOf(InsufficientAvailableLimitException.class);

        assertThat(repository.byCustomer.get(CLIENTE).reserved()).isEqualTo(brl("0"));
        assertThat(repository.reservations).isEmpty();
    }

    @Test
    void pedidoDeReservaExigeTodosOsCampos() {
        assertThatThrownBy(() -> new LimitReservation(null, CLIENTE, brl("1"))).hasMessage("reservationId");
        assertThatThrownBy(() -> new LimitReservation(UUID.randomUUID(), null, brl("1"))).hasMessage("customerId");
        assertThatThrownBy(() -> new LimitReservation(UUID.randomUUID(), CLIENTE, null)).hasMessage("amount");
    }

    @Test
    void faturamentoDevolveAsReservasDoCicloEMarcaCadaUmaComoFaturada() {
        openAccount.execute(CLIENTE, LINHA, LIMITE);
        var primeira = new UUID(0, 11);
        var segunda = new UUID(0, 12);
        reserveLimit.reserve(new LimitReservation(primeira, CLIENTE, brl("100")));
        reserveLimit.reserve(new LimitReservation(segunda, CLIENTE, brl("250.50")));
        var corte = AGORA.plusSeconds(1);

        var faturado = billCycle.bill(CLIENTE, corte);

        assertThat(faturado).isEqualTo(new BilledCycle(CLIENTE, corte, brl("350.50"), List.of(
                new BilledReservation(primeira, brl("100"), AGORA),
                new BilledReservation(segunda, brl("250.50"), AGORA))));
        var conta = repository.byCustomer.get(CLIENTE);
        assertThat(conta.outstandingBalance()).isEqualTo(brl("350.50"));
        assertThat(conta.reserved()).isEqualTo(brl("0"));
        assertThat(conta.lastBilledCycleEnd()).contains(corte);
        assertThat(repository.billedCycleEnd).isEqualTo(Map.of(primeira, corte, segunda, corte));
    }

    @Test
    void faturamentoSemReservasDevolveCicloVazio() {
        openAccount.execute(CLIENTE, LINHA, LIMITE);

        var faturado = billCycle.bill(CLIENTE, AGORA);

        assertThat(faturado.total()).isEqualTo(brl("0"));
        assertThat(faturado.reservations()).isEmpty();
        assertThat(repository.byCustomer.get(CLIENTE).lastBilledCycleEnd()).contains(AGORA);
    }

    @Test
    void faturamentoRepetidoDoMesmoCorteEhRecusadoSemRemarcarReservas() {
        openAccount.execute(CLIENTE, LINHA, LIMITE);
        reserveLimit.reserve(new LimitReservation(new UUID(0, 11), CLIENTE, brl("100")));
        billCycle.bill(CLIENTE, AGORA.plusSeconds(1));

        assertThatThrownBy(() -> billCycle.bill(CLIENTE, AGORA.plusSeconds(1)))
                .isInstanceOf(CycleAlreadyBilledException.class);

        assertThat(repository.byCustomer.get(CLIENTE).outstandingBalance()).isEqualTo(brl("100"));
        assertThat(repository.billedCycleEnd).hasSize(1);
    }

    @Test
    void faturamentoSemContaEhRecusado() {
        assertThatThrownBy(() -> billCycle.bill(CLIENTE, AGORA))
                .isInstanceOf(AccountNotFoundException.class)
                .hasMessageContaining(CLIENTE.toString());
    }

    @Test
    void resultadoDoFaturamentoExigeTodosOsCamposEEhImutavel() {
        var reservas = new ArrayList<BilledReservation>();
        var ciclo = new BilledCycle(CLIENTE, AGORA, brl("0"), reservas);
        reservas.add(new BilledReservation(UUID.randomUUID(), brl("1"), AGORA));

        assertThat(ciclo.reservations()).isEmpty();
        assertThatThrownBy(() -> new BilledCycle(null, AGORA, brl("0"), List.of())).hasMessage("customerId");
        assertThatThrownBy(() -> new BilledCycle(CLIENTE, null, brl("0"), List.of())).hasMessage("cycleEnd");
        assertThatThrownBy(() -> new BilledCycle(CLIENTE, AGORA, null, List.of())).hasMessage("total");
        assertThatThrownBy(() -> new BilledCycle(CLIENTE, AGORA, brl("0"), null)).hasMessage("reservations");
        assertThatThrownBy(() -> new BilledReservation(null, brl("1"), AGORA)).hasMessage("reservationId");
        assertThatThrownBy(() -> new BilledReservation(UUID.randomUUID(), null, AGORA)).hasMessage("amount");
        assertThatThrownBy(() -> new BilledReservation(UUID.randomUUID(), brl("1"), null))
                .hasMessage("reservedAt");
    }

    @Test
    void pagamentoBaixaOSaldoEGravaOPagamento() {
        openAccount.execute(CLIENTE, LINHA, LIMITE);
        reserveLimit.reserve(new LimitReservation(new UUID(0, 11), CLIENTE, brl("400")));
        billCycle.bill(CLIENTE, AGORA.plusSeconds(1));
        var pagamento = new UUID(0, 21);

        applyPayment.applyPayment(new BalancePayment(pagamento, CLIENTE, brl("150")));

        var conta = repository.byCustomer.get(CLIENTE);
        assertThat(conta.outstandingBalance()).isEqualTo(brl("250"));
        assertThat(conta.available()).isEqualTo(brl("750"));
        assertThat(repository.payments).containsExactly(
                new AppliedPayment(pagamento, new AccountId(new UUID(0, 1)), brl("150"), AGORA));
    }

    @Test
    void pagamentoRecusadoNaoGravaNada() {
        openAccount.execute(CLIENTE, LINHA, LIMITE);

        assertThatThrownBy(() -> applyPayment.applyPayment(new BalancePayment(UUID.randomUUID(), CLIENTE, brl("1"))))
                .isInstanceOf(PaymentExceedsOutstandingBalanceException.class);
        assertThatThrownBy(() -> applyPayment.applyPayment(
                new BalancePayment(UUID.randomUUID(), new UUID(0, 5), brl("1"))))
                .isInstanceOf(AccountNotFoundException.class);
        assertThat(repository.payments).isEmpty();
    }

    @Test
    void pedidoDeBaixaExigeTodosOsCampos() {
        assertThatThrownBy(() -> new BalancePayment(null, CLIENTE, brl("1"))).hasMessage("paymentId");
        assertThatThrownBy(() -> new BalancePayment(UUID.randomUUID(), null, brl("1"))).hasMessage("customerId");
        assertThatThrownBy(() -> new BalancePayment(UUID.randomUUID(), CLIENTE, null)).hasMessage("amount");
    }
}
