package com.eriksonwilliam.revolvingcredit.account.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.account.InsufficientAvailableLimitException;
import com.eriksonwilliam.revolvingcredit.shared.CurrencyMismatchException;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AccountTest {

    private static final AccountId ID = new AccountId(new UUID(0, 1));
    private static final UUID CLIENTE = new UUID(0, 99);
    private static final UUID LINHA = new UUID(0, 77);
    private static final Instant ABERTURA = Instant.parse("2026-03-01T09:30:00Z");
    private static final Instant DEPOIS = ABERTURA.plusSeconds(60);

    private static Money brl(String valor) {
        return Money.of(new BigDecimal(valor), "BRL");
    }

    private static Account conta(String limite) {
        return Account.open(ID, CLIENTE, LINHA, brl(limite), ABERTURA);
    }

    private static Account restaurada(Money limite, Money saldo, Money reservado) {
        return Account.restore(ID, CLIENTE, LINHA, limite, saldo, reservado, ABERTURA, ABERTURA);
    }

    private static InvalidAccountDataException invalido(Runnable acao) {
        try {
            acao.run();
        } catch (InvalidAccountDataException esperado) {
            return esperado;
        }
        throw new AssertionError("esperava InvalidAccountDataException");
    }

    @Test
    void aberturaComecaSemSaldoNemReserva() {
        var conta = conta("1000");

        assertThat(conta.id()).isEqualTo(ID);
        assertThat(conta.customerId()).isEqualTo(CLIENTE);
        assertThat(conta.creditLineId()).isEqualTo(LINHA);
        assertThat(conta.totalLimit()).isEqualTo(brl("1000"));
        assertThat(conta.outstandingBalance()).isEqualTo(brl("0"));
        assertThat(conta.reserved()).isEqualTo(brl("0"));
        assertThat(conta.available()).isEqualTo(brl("1000"));
        assertThat(conta.createdAt()).isEqualTo(ABERTURA);
        assertThat(conta.updatedAt()).isEqualTo(ABERTURA);
    }

    @Test
    void disponivelEhLimiteMenosSaldoMenosReservado() {
        var conta = restaurada(brl("1000"), brl("250.50"), brl("100.25"));

        assertThat(conta.available()).isEqualTo(brl("649.25"));
    }

    @Test
    void reservaDiminuiODisponivelERegistraAReserva() {
        var conta = conta("1000");
        var compra = UUID.randomUUID();

        var reserva = conta.reserve(compra, brl("400"), DEPOIS);

        assertThat(reserva).isEqualTo(new Reservation(compra, ID, brl("400"), DEPOIS));
        assertThat(conta.reserved()).isEqualTo(brl("400"));
        assertThat(conta.available()).isEqualTo(brl("600"));
        assertThat(conta.outstandingBalance()).isEqualTo(brl("0"));
        assertThat(conta.updatedAt()).isEqualTo(DEPOIS);
    }

    @Test
    void reservaDoValorExatoDoDisponivelPassaEAProximaNao() {
        var conta = conta("1000");
        conta.reserve(UUID.randomUUID(), brl("999.99"), DEPOIS);

        conta.reserve(UUID.randomUUID(), brl("0.01"), DEPOIS);

        assertThat(conta.available()).isEqualTo(brl("0"));
        assertThatThrownBy(() -> conta.reserve(UUID.randomUUID(), brl("0.01"), DEPOIS))
                .isInstanceOf(InsufficientAvailableLimitException.class)
                .hasMessageContaining(CLIENTE.toString());
    }

    @Test
    void reservaAcimaDoDisponivelEhRecusadaSemAlterarAConta() {
        var conta = conta("1000");

        assertThatThrownBy(() -> conta.reserve(UUID.randomUUID(), brl("1000.01"), DEPOIS))
                .isInstanceOf(InsufficientAvailableLimitException.class);

        assertThat(conta.reserved()).isEqualTo(brl("0"));
        assertThat(conta.updatedAt()).isEqualTo(ABERTURA);
    }

    @Test
    void saldoDevedorTambemConsomeODisponivel() {
        var conta = restaurada(brl("1000"), brl("900"), brl("0"));

        assertThatThrownBy(() -> conta.reserve(UUID.randomUUID(), brl("100.01"), DEPOIS))
                .isInstanceOf(InsufficientAvailableLimitException.class);
        conta.reserve(UUID.randomUUID(), brl("100"), DEPOIS);
        assertThat(conta.available()).isEqualTo(brl("0"));
    }

    @Test
    void reservasSucessivasNuncaUltrapassamOLimite() {
        var conta = conta("1000");
        int aceitas = 0;

        for (int tentativa = 0; tentativa < 10; tentativa++) {
            try {
                conta.reserve(UUID.randomUUID(), brl("150"), DEPOIS);
                aceitas++;
            } catch (InsufficientAvailableLimitException recusada) {
                assertThat(conta.available().isGreaterThan(brl("150"))).isFalse();
            }
            assertThat(conta.available().isNegative()).isFalse();
        }

        assertThat(aceitas).isEqualTo(6);
        assertThat(conta.reserved()).isEqualTo(brl("900"));
    }

    @Test
    void reservaZeroOuNegativaEhInvalida() {
        var conta = conta("1000");

        assertThat(invalido(() -> conta.reserve(UUID.randomUUID(), brl("0"), DEPOIS)).field()).isEqualTo("amount");
        assertThat(invalido(() -> conta.reserve(UUID.randomUUID(), brl("-1"), DEPOIS)).field()).isEqualTo("amount");
        assertThat(conta.reserved()).isEqualTo(brl("0"));
    }

    @Test
    void reservaEmOutraMoedaEhRecusada() {
        var conta = conta("1000");

        assertThatThrownBy(() -> conta.reserve(UUID.randomUUID(), Money.of(BigDecimal.TEN, "USD"), DEPOIS))
                .isInstanceOf(CurrencyMismatchException.class);
        assertThat(conta.reserved()).isEqualTo(brl("0"));
    }

    @Test
    void reservaNaoPodeRetrocederNoTempo() {
        var conta = conta("1000");

        assertThat(invalido(() -> conta.reserve(UUID.randomUUID(), brl("1"), ABERTURA.minusSeconds(1))).field())
                .isEqualTo("updatedAt");
        assertThat(conta.reserved()).isEqualTo(brl("0"));
    }

    @Test
    void reservaExigeIdentificadorValorEInstante() {
        var conta = conta("1000");

        assertThatThrownBy(() -> conta.reserve(null, brl("1"), DEPOIS)).hasMessage("reservationId");
        assertThatThrownBy(() -> conta.reserve(UUID.randomUUID(), null, DEPOIS)).hasMessage("amount");
        assertThatThrownBy(() -> conta.reserve(UUID.randomUUID(), brl("1"), null)).hasMessage("now");
    }

    @Test
    void aberturaExigeDadosObrigatorios() {
        assertThatThrownBy(() -> Account.open(null, CLIENTE, LINHA, brl("1"), ABERTURA)).hasMessage("id");
        assertThat(invalido(() -> Account.open(ID, null, LINHA, brl("1"), ABERTURA)).field()).isEqualTo("customerId");
        assertThat(invalido(() -> Account.open(ID, CLIENTE, null, brl("1"), ABERTURA)).field())
                .isEqualTo("creditLineId");
        assertThatThrownBy(() -> Account.open(ID, CLIENTE, LINHA, null, ABERTURA)).hasMessage("totalLimit");
        assertThatThrownBy(() -> Account.open(ID, CLIENTE, LINHA, brl("1"), null)).hasMessage("createdAt");
        assertThat(invalido(() -> conta("0")).field()).isEqualTo("totalLimit");
    }

    @Test
    void restauracaoRejeitaEstadoIncoerente() {
        var usd = Money.of(BigDecimal.ZERO, "USD");

        assertThat(invalido(() -> restaurada(brl("1000"), usd, brl("0"))).field()).isEqualTo("currency");
        assertThat(invalido(() -> restaurada(brl("1000"), brl("0"), usd)).field()).isEqualTo("currency");
        assertThat(invalido(() -> restaurada(brl("1000"), brl("-1"), brl("0"))).field())
                .isEqualTo("outstandingBalance");
        assertThat(invalido(() -> restaurada(brl("1000"), brl("0"), brl("-1"))).field()).isEqualTo("reserved");
        assertThat(invalido(() -> restaurada(brl("1000"), brl("600"), brl("400.01"))))
                .hasMessageContaining("excedem o limite total");
        assertThat(invalido(() -> Account.restore(ID, CLIENTE, LINHA, brl("1"), brl("0"), brl("0"), DEPOIS,
                ABERTURA)).field()).isEqualTo("updatedAt");
        assertThatThrownBy(() -> restaurada(brl("1"), null, brl("0"))).hasMessage("outstandingBalance");
        assertThatThrownBy(() -> restaurada(brl("1"), brl("0"), null)).hasMessage("reserved");
        assertThatThrownBy(() -> Account.restore(ID, CLIENTE, LINHA, brl("1"), brl("0"), brl("0"), ABERTURA, null))
                .hasMessage("updatedAt");
    }

    @Test
    void restauraContaNoLimite() {
        var conta = restaurada(brl("1000"), brl("600"), brl("400"));

        assertThat(conta.available()).isEqualTo(brl("0"));
    }

    @Test
    void igualdadePeloIdentificador() {
        var conta = conta("1000");
        var mesma = restaurada(brl("50"), brl("0"), brl("10"));
        var outra = Account.open(new AccountId(new UUID(0, 2)), CLIENTE, LINHA, brl("1000"), ABERTURA);

        assertThat(conta).isEqualTo(mesma).hasSameHashCodeAs(mesma);
        assertThat(conta).isNotEqualTo(outra).isNotEqualTo("outra coisa");
        assertThat(conta).hasToString("Account[id=%s]".formatted(ID.value()));
    }

    @Test
    void identificadorEhObrigatorio() {
        assertThat(invalido(() -> new AccountId(null)).field()).isEqualTo("id");
    }
}
