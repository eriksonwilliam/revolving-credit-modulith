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

    @Test
    void textoMostraQuantiaEMoeda() {
        assertThat(Money.of(new BigDecimal("1500"), "BRL")).hasToString("1500.00 BRL");
    }
}
