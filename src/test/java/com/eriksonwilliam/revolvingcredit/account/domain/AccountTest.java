package com.eriksonwilliam.revolvingcredit.account.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.account.CycleAlreadyBilledException;
import com.eriksonwilliam.revolvingcredit.account.InsufficientAvailableLimitException;
import com.eriksonwilliam.revolvingcredit.account.PaymentExceedsOutstandingBalanceException;
import com.eriksonwilliam.revolvingcredit.shared.CurrencyMismatchException;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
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
        return Account.restore(ID, CLIENTE, LINHA, limite, saldo, reservado, ABERTURA, ABERTURA, null);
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
                ABERTURA, null)).field()).isEqualTo("updatedAt");
        assertThatThrownBy(() -> restaurada(brl("1"), null, brl("0"))).hasMessage("outstandingBalance");
        assertThatThrownBy(() -> restaurada(brl("1"), brl("0"), null)).hasMessage("reserved");
        assertThatThrownBy(() -> Account.restore(ID, CLIENTE, LINHA, brl("1"), brl("0"), brl("0"), ABERTURA, null,
                null)).hasMessage("updatedAt");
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

    @Test
    void faturamentoMoveAsReservasDoReservadoParaOSaldoSemMudarODisponivel() {
        var conta = conta("1000");
        var corte = DEPOIS.plusSeconds(60);
        var reservas = List.of(
                conta.reserve(new UUID(0, 11), brl("100"), DEPOIS),
                conta.reserve(new UUID(0, 12), brl("250.50"), DEPOIS),
                conta.reserve(new UUID(0, 13), brl("49.50"), DEPOIS.plusSeconds(59)));
        var depoisDaCompra = conta.reserve(new UUID(0, 14), brl("30"), corte);
        var disponivelAntes = conta.available();

        var total = conta.bill(corte, reservas, corte.plusSeconds(1));

        assertThat(total).isEqualTo(brl("400.00"));
        assertThat(conta.outstandingBalance()).isEqualTo(brl("400.00"));
        assertThat(conta.reserved()).isEqualTo(depoisDaCompra.amount());
        assertThat(conta.available()).isEqualTo(disponivelAntes).isEqualTo(brl("570.00"));
        assertThat(conta.lastBilledCycleEnd()).contains(corte);
        assertThat(conta.updatedAt()).isEqualTo(corte.plusSeconds(1));
    }

    @Test
    void faturamentoSemReservasFaturaZeroERegistraOCorte() {
        var conta = conta("1000");

        assertThat(conta.bill(DEPOIS, List.of(), DEPOIS)).isEqualTo(brl("0.00"));

        assertThat(conta.outstandingBalance()).isEqualTo(brl("0"));
        assertThat(conta.reserved()).isEqualTo(brl("0"));
        assertThat(conta.lastBilledCycleEnd()).contains(DEPOIS);
    }

    @Test
    void contaNovaNaoTemCorteFaturado() {
        assertThat(conta("1000").lastBilledCycleEnd()).isEmpty();
    }

    @Test
    void corteIgualOuAnteriorAoUltimoFaturadoEhRecusadoSemAlterarAConta() {
        var conta = conta("1000");
        conta.bill(DEPOIS, List.of(conta.reserve(new UUID(0, 11), brl("100"), ABERTURA)), DEPOIS);
        conta.reserve(new UUID(0, 12), brl("50"), DEPOIS);

        for (var corte : List.of(DEPOIS, DEPOIS.minusSeconds(1))) {
            assertThatThrownBy(() -> conta.bill(corte, List.of(), DEPOIS.plusSeconds(5)))
                    .isInstanceOf(CycleAlreadyBilledException.class)
                    .hasMessageContaining(CLIENTE.toString())
                    .hasMessageContaining(DEPOIS.toString());
        }

        assertThat(conta.outstandingBalance()).isEqualTo(brl("100"));
        assertThat(conta.reserved()).isEqualTo(brl("50"));
        assertThat(conta.lastBilledCycleEnd()).contains(DEPOIS);
        assertThat(conta.updatedAt()).isEqualTo(DEPOIS);
    }

    @Test
    void corteSeguinteFaturaSoAsReservasNovas() {
        var conta = conta("1000");
        conta.bill(DEPOIS, List.of(conta.reserve(new UUID(0, 11), brl("100"), ABERTURA)), DEPOIS);
        var nova = conta.reserve(new UUID(0, 12), brl("50"), DEPOIS);

        assertThat(conta.bill(DEPOIS.plusSeconds(1), List.of(nova), DEPOIS.plusSeconds(1))).isEqualTo(brl("50"));

        assertThat(conta.outstandingBalance()).isEqualTo(brl("150"));
        assertThat(conta.reserved()).isEqualTo(brl("0"));
    }

    @Test
    void corteEhExclusivo() {
        var conta = conta("1000");
        var noCorte = conta.reserve(new UUID(0, 11), brl("100"), DEPOIS);

        assertThat(invalido(() -> conta.bill(DEPOIS, List.of(noCorte), DEPOIS)).getMessage())
                .contains("não é anterior ao corte");
        assertThat(conta.reserved()).isEqualTo(brl("100"));
        assertThat(conta.lastBilledCycleEnd()).isEmpty();
    }

    @Test
    void faturamentoRejeitaReservasIncoerentesSemAlterarAConta() {
        var conta = conta("1000");
        var propria = conta.reserve(new UUID(0, 11), brl("100"), ABERTURA);
        var deOutraConta = new Reservation(new UUID(0, 12), new AccountId(new UUID(0, 2)), brl("1"), ABERTURA);
        var naoReservada = new Reservation(new UUID(0, 13), ID, brl("0.01"), ABERTURA);
        var emDolar = new Reservation(new UUID(0, 14), ID, Money.of(BigDecimal.ONE, "USD"), ABERTURA);

        assertThat(invalido(() -> conta.bill(DEPOIS, List.of(propria, deOutraConta), DEPOIS)).getMessage())
                .contains("outra conta");
        assertThat(invalido(() -> conta.bill(DEPOIS, List.of(propria, naoReservada), DEPOIS)).field())
                .isEqualTo("reserved");
        assertThatThrownBy(() -> conta.bill(DEPOIS, List.of(emDolar), DEPOIS))
                .isInstanceOf(CurrencyMismatchException.class);
        assertThat(invalido(() -> conta.bill(DEPOIS, List.of(propria), ABERTURA.minusSeconds(1))).field())
                .isEqualTo("updatedAt");

        assertThat(conta.reserved()).isEqualTo(brl("100"));
        assertThat(conta.outstandingBalance()).isEqualTo(brl("0"));
        assertThat(conta.lastBilledCycleEnd()).isEmpty();
    }

    @Test
    void faturamentoExigeCorteReservasEInstante() {
        var conta = conta("1000");

        assertThatThrownBy(() -> conta.bill(null, List.of(), DEPOIS)).hasMessage("cycleEnd");
        assertThatThrownBy(() -> conta.bill(DEPOIS, null, DEPOIS)).hasMessage("reservations");
        assertThatThrownBy(() -> conta.bill(DEPOIS, List.of(), null)).hasMessage("now");
    }

    @Test
    void restauraOUltimoCorteFaturado() {
        var conta = Account.restore(ID, CLIENTE, LINHA, brl("1000"), brl("100"), brl("0"), ABERTURA, DEPOIS,
                DEPOIS);

        assertThat(conta.lastBilledCycleEnd()).contains(DEPOIS);
        assertThatThrownBy(() -> conta.bill(DEPOIS, List.of(), DEPOIS)).isInstanceOf(CycleAlreadyBilledException.class);
    }

    /**
     * Propriedade: em qualquer sequência de reservas e faturamentos, cada reserva
     * é faturada no máximo uma vez, saldo + reservado é a soma das reservas e o
     * disponível nunca muda num faturamento.
     */
    @Test
    void reservasEFaturamentosIntercaladosPreservamOsTotais() {
        var aleatorio = new Random(20260311);
        for (int rodada = 0; rodada < 200; rodada++) {
            var conta = conta("1000");
            var instante = ABERTURA;
            var abertas = new ArrayList<Reservation>();
            var somaReservada = brl("0");
            var somaFaturada = brl("0");
            for (int passo = 0; passo < 30; passo++) {
                instante = instante.plusSeconds(1 + aleatorio.nextInt(5));
                if (aleatorio.nextBoolean()) {
                    var valor = brl("%d.%02d".formatted(aleatorio.nextInt(80), aleatorio.nextInt(100)));
                    if (valor.isPositive() && !valor.isGreaterThan(conta.available())) {
                        abertas.add(conta.reserve(UUID.randomUUID(), valor, instante));
                        somaReservada = somaReservada.plus(valor);
                    }
                } else {
                    var corte = instante;
                    var doCiclo = abertas.stream().filter(r -> r.createdAt().isBefore(corte)).toList();
                    var disponivel = conta.available();
                    somaFaturada = somaFaturada.plus(conta.bill(corte, doCiclo, corte));
                    abertas.removeAll(doCiclo);
                    assertThat(conta.available()).isEqualTo(disponivel);
                }
                assertThat(conta.outstandingBalance()).isEqualTo(somaFaturada);
                assertThat(conta.outstandingBalance().plus(conta.reserved())).isEqualTo(somaReservada);
                assertThat(conta.available()).isEqualTo(brl("1000").minus(somaReservada));
            }
        }
    }

    @Test
    void pagamentoReduzOSaldoELiberaOMesmoValorNoDisponivel() {
        var conta = Account.restore(ID, CLIENTE, LINHA, brl("1000"), brl("400"), brl("30"), ABERTURA, ABERTURA,
                ABERTURA);
        var pagamento = new UUID(0, 21);

        var aplicado = conta.applyPayment(pagamento, brl("150"), DEPOIS);

        assertThat(aplicado).isEqualTo(new AppliedPayment(pagamento, ID, brl("150"), DEPOIS));
        assertThat(conta.outstandingBalance()).isEqualTo(brl("250"));
        assertThat(conta.reserved()).isEqualTo(brl("30"));
        assertThat(conta.available()).isEqualTo(brl("720"));
        assertThat(conta.updatedAt()).isEqualTo(DEPOIS);

        conta.applyPayment(new UUID(0, 22), brl("250"), DEPOIS);
        assertThat(conta.outstandingBalance()).isEqualTo(brl("0"));
        assertThat(conta.available()).isEqualTo(brl("970"));
    }

    @Test
    void pagamentoMaiorQueOSaldoEhRecusadoSemAlterarAConta() {
        var conta = Account.restore(ID, CLIENTE, LINHA, brl("1000"), brl("100"), brl("0"), ABERTURA, ABERTURA,
                null);

        assertThatThrownBy(() -> conta.applyPayment(new UUID(0, 21), brl("100.01"), DEPOIS))
                .isInstanceOf(PaymentExceedsOutstandingBalanceException.class)
                .hasMessageContaining(CLIENTE.toString());
        assertThatThrownBy(() -> conta("1000").applyPayment(new UUID(0, 21), brl("0.01"), DEPOIS))
                .isInstanceOf(PaymentExceedsOutstandingBalanceException.class);

        assertThat(conta.outstandingBalance()).isEqualTo(brl("100"));
        assertThat(conta.updatedAt()).isEqualTo(ABERTURA);
    }

    @Test
    void pagamentoInvalidoEhRecusado() {
        var conta = Account.restore(ID, CLIENTE, LINHA, brl("1000"), brl("100"), brl("0"), ABERTURA, DEPOIS, null);

        assertThat(invalido(() -> conta.applyPayment(new UUID(0, 21), brl("0"), DEPOIS)).field()).isEqualTo("amount");
        assertThat(invalido(() -> conta.applyPayment(new UUID(0, 21), brl("-1"), DEPOIS)).field())
                .isEqualTo("amount");
        assertThat(invalido(() -> conta.applyPayment(new UUID(0, 21), brl("1"), ABERTURA)).field())
                .isEqualTo("updatedAt");
        assertThatThrownBy(() -> conta.applyPayment(new UUID(0, 21), Money.of(BigDecimal.ONE, "USD"), DEPOIS))
                .isInstanceOf(CurrencyMismatchException.class);
        assertThatThrownBy(() -> conta.applyPayment(null, brl("1"), DEPOIS)).hasMessage("paymentId");
        assertThatThrownBy(() -> conta.applyPayment(new UUID(0, 21), null, DEPOIS)).hasMessage("amount");
        assertThatThrownBy(() -> conta.applyPayment(new UUID(0, 21), brl("1"), null)).hasMessage("now");
        assertThat(conta.outstandingBalance()).isEqualTo(brl("100"));
    }

    /**
     * Propriedade: em qualquer sequência de reservas, faturamentos e pagamentos,
     * saldo = faturado - pago, saldo + reservado = reservado total - pago e o
     * pagamento sobe o disponível exatamente pelo valor pago.
     */
    @Test
    void reservasFaturamentosEPagamentosPreservamOsTotais() {
        var aleatorio = new Random(20260401);
        for (int rodada = 0; rodada < 200; rodada++) {
            var conta = conta("1000");
            var instante = ABERTURA;
            var abertas = new ArrayList<Reservation>();
            var reservado = brl("0");
            var faturado = brl("0");
            var pago = brl("0");
            for (int passo = 0; passo < 40; passo++) {
                instante = instante.plusSeconds(1 + aleatorio.nextInt(5));
                int acao = aleatorio.nextInt(3);
                if (acao == 0) {
                    var valor = brl("%d.%02d".formatted(aleatorio.nextInt(80), aleatorio.nextInt(100)));
                    if (valor.isPositive() && !valor.isGreaterThan(conta.available())) {
                        abertas.add(conta.reserve(UUID.randomUUID(), valor, instante));
                        reservado = reservado.plus(valor);
                    }
                } else if (acao == 1) {
                    var corte = instante;
                    var doCiclo = abertas.stream().filter(r -> r.createdAt().isBefore(corte)).toList();
                    faturado = faturado.plus(conta.bill(corte, doCiclo, corte));
                    abertas.removeAll(doCiclo);
                } else if (conta.outstandingBalance().isPositive()) {
                    var saldo = conta.outstandingBalance().amount();
                    var valor = brl(saldo.multiply(new BigDecimal(aleatorio.nextInt(100) + 1))
                            .divide(new BigDecimal(100), 2, RoundingMode.DOWN).max(new BigDecimal("0.01"))
                            .toPlainString());
                    var disponivel = conta.available();
                    conta.applyPayment(UUID.randomUUID(), valor, instante);
                    pago = pago.plus(valor);
                    assertThat(conta.available()).isEqualTo(disponivel.plus(valor));
                }
                assertThat(conta.outstandingBalance()).isEqualTo(faturado.minus(pago));
                assertThat(conta.outstandingBalance().plus(conta.reserved())).isEqualTo(reservado.minus(pago));
                assertThat(conta.available()).isEqualTo(brl("1000").minus(reservado).plus(pago));
            }
        }
    }
}
