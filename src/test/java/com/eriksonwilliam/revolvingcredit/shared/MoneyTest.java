package com.eriksonwilliam.revolvingcredit.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Currency;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class MoneyTest {

    private static final Currency BRL = Currency.getInstance("BRL");

    @ParameterizedTest
    @CsvSource({
        "10, 10.00",
        "10.5, 10.50",
        "0.125, 0.12",
        "0.135, 0.14",
        "-0.125, -0.12",
        "2.675, 2.68",
        "1234567890123456.789, 1234567890123456.79"
    })
    void normalizaParaEscalaDoisComArredondamentoBancario(String entrada, String esperado) {
        var money = Money.of(new BigDecimal(entrada), "BRL");

        assertThat(money.amount()).isEqualTo(new BigDecimal(esperado));
        assertThat(money.amount().scale()).isEqualTo(Money.SCALE);
    }

    @Test
    void igualdadeNaoDependeDaEscalaDeEntrada() {
        var variacoes = new String[] {"10", "10.0", "10.00", "10.000", "9.995"};

        for (var entrada : variacoes) {
            var money = Money.of(new BigDecimal(entrada), "BRL");
            assertThat(money).isEqualTo(Money.of(new BigDecimal("10.00"), "BRL"));
            assertThat(money.hashCode()).isEqualTo(Money.of(new BigDecimal("10.00"), "BRL").hashCode());
        }
    }

    @Test
    void normalizacaoEhIdempotente() {
        var uma = Money.of(new BigDecimal("3.14159"), "BRL");
        var duas = new Money(uma.amount(), uma.currency());

        assertThat(duas).isEqualTo(uma);
        assertThat(duas.amount()).isEqualTo(new BigDecimal("3.14"));
    }

    @Test
    void mesmaQuantiaEmMoedasDiferentesNaoEhIgual() {
        assertThat(Money.of(BigDecimal.TEN, "BRL")).isNotEqualTo(Money.of(BigDecimal.TEN, "USD"));
    }

    @Test
    void construtorCanonicoAceitaCurrency() {
        var money = new Money(new BigDecimal("1.5"), BRL);

        assertThat(money.currency()).isEqualTo(BRL);
        assertThat(money.currencyCode()).isEqualTo("BRL");
        assertThat(money.amount()).isEqualTo(new BigDecimal("1.50"));
    }

    @Test
    void positividade() {
        assertThat(Money.of(new BigDecimal("0.01"), "BRL").isPositive()).isTrue();
        assertThat(Money.of(BigDecimal.ZERO, "BRL").isPositive()).isFalse();
        assertThat(Money.of(new BigDecimal("0.004"), "BRL").isPositive())
                .as("0.004 arredonda para 0.00")
                .isFalse();
        assertThat(Money.of(new BigDecimal("-0.01"), "BRL").isPositive()).isFalse();
    }

    @Test
    void exigeQuantiaEMoeda() {
        assertThatThrownBy(() -> new Money(null, BRL))
                .isInstanceOf(InvalidMoneyException.class)
                .hasMessage("Valor monetário inválido: quantia obrigatória");
        assertThatThrownBy(() -> new Money(BigDecimal.ONE, null))
                .isInstanceOf(InvalidMoneyException.class)
                .hasMessage("Valor monetário inválido: moeda obrigatória");
        assertThatThrownBy(() -> Money.of(null, "BRL")).isInstanceOf(InvalidMoneyException.class);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "brl", "BR", "BRLL", "R$", "12A"})
    void rejeitaCodigoForaDoFormatoIso(String codigo) {
        assertThatThrownBy(() -> Money.of(BigDecimal.ONE, codigo))
                .isInstanceOf(InvalidMoneyException.class)
                .hasMessageContaining("três letras maiúsculas");
    }

    @Test
    void rejeitaCodigoQueNaoExisteNoIso() {
        assertThatThrownBy(() -> Money.of(BigDecimal.ONE, "ZZZ"))
                .isInstanceOf(InvalidMoneyException.class)
                .hasMessageContaining("ZZZ não existe");
    }

    private static Money brl(String valor) {
        return Money.of(new BigDecimal(valor), "BRL");
    }

    private static final String[] AMOSTRAS = {"0", "0.01", "1", "10.50", "999.99", "-3.25", "1234567.89"};

    @Test
    void zeroEhElementoNeutro() {
        var zero = Money.zero(BRL);

        assertThat(zero.amount()).isEqualTo(new BigDecimal("0.00"));
        for (var valor : AMOSTRAS) {
            assertThat(brl(valor).plus(zero)).isEqualTo(brl(valor));
            assertThat(brl(valor).minus(zero)).isEqualTo(brl(valor));
        }
    }

    @Test
    void somaEhComutativaEAssociativa() {
        for (var a : AMOSTRAS) {
            for (var b : AMOSTRAS) {
                assertThat(brl(a).plus(brl(b))).isEqualTo(brl(b).plus(brl(a)));
                for (var c : AMOSTRAS) {
                    assertThat(brl(a).plus(brl(b)).plus(brl(c))).isEqualTo(brl(a).plus(brl(b).plus(brl(c))));
                }
            }
        }
    }

    @Test
    void subtracaoDesfazASoma() {
        for (var a : AMOSTRAS) {
            for (var b : AMOSTRAS) {
                assertThat(brl(a).plus(brl(b)).minus(brl(b))).isEqualTo(brl(a));
                assertThat(brl(a).minus(brl(a))).isEqualTo(Money.zero(BRL));
            }
        }
    }

    @Test
    void comparacaoPelaQuantia() {
        assertThat(brl("10.01").isGreaterThan(brl("10"))).isTrue();
        assertThat(brl("10").isGreaterThan(brl("10.00"))).isFalse();
        assertThat(brl("9.99").isGreaterThan(brl("10"))).isFalse();
        for (var a : AMOSTRAS) {
            for (var b : AMOSTRAS) {
                assertThat(brl(a).isGreaterThan(brl(b)) && brl(b).isGreaterThan(brl(a)))
                        .as("antissimetria entre %s e %s", a, b)
                        .isFalse();
            }
        }
    }

    @Test
    void sinal() {
        assertThat(brl("-0.01").isNegative()).isTrue();
        assertThat(brl("0").isNegative()).isFalse();
        assertThat(brl("0.01").isNegative()).isFalse();
        assertThat(brl("10").minus(brl("10.01")).isNegative()).isTrue();
    }

    @Test
    void operacoesEntreMoedasDiferentesSaoRejeitadas() {
        var usd = Money.of(BigDecimal.ONE, "USD");

        assertThatThrownBy(() -> brl("1").plus(usd))
                .isInstanceOf(CurrencyMismatchException.class)
                .hasMessage("Moedas diferentes: esperada BRL, recebida USD");
        assertThatThrownBy(() -> brl("1").minus(usd)).isInstanceOf(CurrencyMismatchException.class);
        assertThatThrownBy(() -> brl("1").isGreaterThan(usd)).isInstanceOfSatisfying(
                CurrencyMismatchException.class, erro -> {
                    assertThat(erro.expected()).isEqualTo(BRL);
                    assertThat(erro.actual()).isEqualTo(Currency.getInstance("USD"));
                });
    }

    @Test
    void operacaoComValorAusenteEhRejeitada() {
        assertThatThrownBy(() -> brl("1").plus(null))
                .isInstanceOf(InvalidMoneyException.class)
                .hasMessageContaining("valor da operação obrigatório");
        assertThatThrownBy(() -> Money.zero(null)).isInstanceOf(InvalidMoneyException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"10", "10.5", "10.50", "10.500", "0.01", "-0.01", "0", "99999999999999999.99",
        "-99999999999999999.99", "1E+2"})
    void ofExactAceitaAteDuasCasasDentroDoTetoSemArredondar(String entrada) {
        var exato = Money.ofExact(new BigDecimal(entrada), "BRL");

        assertThat(exato).isEqualTo(Money.of(new BigDecimal(entrada), "BRL"));
        assertThat(exato.amount().compareTo(new BigDecimal(entrada))).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.001", "10.005", "-0.125", "1E-3"})
    void ofExactRecusaMaisDeDuasCasasEmVezDeArredondar(String entrada) {
        assertThatThrownBy(() -> Money.ofExact(new BigDecimal(entrada), "BRL"))
                .isInstanceOf(InvalidMoneyException.class)
                .hasMessageContaining("mais de 2 casas decimais");
    }

    @ParameterizedTest
    @ValueSource(strings = {"100000000000000000", "-100000000000000000", "100000000000000000.00", "1E+400"})
    void ofExactRecusaModuloNoTetoOuAcima(String entrada) {
        assertThatThrownBy(() -> Money.ofExact(new BigDecimal(entrada), "BRL"))
                .isInstanceOf(InvalidMoneyException.class)
                .hasMessageContaining("limite de entrada");
        assertThat(Money.INPUT_LIMIT).isEqualTo(new BigDecimal("100000000000000000"));
    }

    @Test
    void ofExactExigeQuantiaEMoedaIso() {
        assertThatThrownBy(() -> Money.ofExact(null, "BRL")).hasMessageContaining("quantia obrigatória");
        assertThatThrownBy(() -> Money.ofExact(BigDecimal.ONE, "ZZZ")).isInstanceOf(InvalidMoneyException.class);
    }

    @Test
    void textoMostraQuantiaEMoeda() {
        assertThat(Money.of(new BigDecimal("1500"), "BRL")).hasToString("1500.00 BRL");
    }
}
