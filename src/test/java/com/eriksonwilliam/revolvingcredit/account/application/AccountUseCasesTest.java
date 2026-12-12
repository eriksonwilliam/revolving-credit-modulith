package com.eriksonwilliam.revolvingcredit.account.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.account.AccountNotFoundException;
import com.eriksonwilliam.revolvingcredit.account.InsufficientAvailableLimitException;
import com.eriksonwilliam.revolvingcredit.account.LimitReservation;
import com.eriksonwilliam.revolvingcredit.account.domain.AccountId;
import com.eriksonwilliam.revolvingcredit.account.domain.Reservation;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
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
}
