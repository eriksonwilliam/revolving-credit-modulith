package com.eriksonwilliam.revolvingcredit.shared;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;

/**
 * Valor monetário: quantia em {@link BigDecimal} e moeda ISO 4217.
 *
 * <p>A quantia é sempre normalizada para escala 2 com {@link RoundingMode#HALF_EVEN}
 * (arredondamento bancário), para que {@code 10}, {@code 10.0} e {@code 10.00}
 * sejam o mesmo valor e a igualdade do record funcione. A persistência usa
 * {@code NUMERIC(19,2)} mais uma coluna com o código da moeda.
 *
 * <p>Aritmética e comparação só entre valores da mesma moeda; moedas diferentes
 * lançam {@link CurrencyMismatchException}. Não há conversão de câmbio.
 *
 * <p>A escala é fixa em 2 mesmo para moedas com outra quantidade de casas
 * decimais no ISO 4217; ver ADR-004.
 *
 * @param amount quantia, escala 2
 * @param currency moeda ISO 4217
 */
public record Money(BigDecimal amount, Currency currency) {

    public static final int SCALE = 2;
    public static final RoundingMode ROUNDING = RoundingMode.HALF_EVEN;

    public Money {
        if (amount == null) {
            throw new InvalidMoneyException("quantia obrigatória");
        }
        if (currency == null) {
            throw new InvalidMoneyException("moeda obrigatória");
        }
        amount = amount.setScale(SCALE, ROUNDING);
    }

    /**
     * Cria a partir do código ISO 4217 em maiúsculas, como {@code BRL}.
     *
     * @throws InvalidMoneyException se a quantia faltar ou o código não for ISO 4217
     */
    public static Money of(BigDecimal amount, String currencyCode) {
        return new Money(amount, currencyOf(currencyCode));
    }

    /**
     * Teto exclusivo do módulo de uma quantia de entrada: as colunas
     * {@code NUMERIC(19,2)} guardam no máximo 17 dígitos inteiros.
     */
    public static final BigDecimal INPUT_LIMIT = BigDecimal.TEN.pow(17);

    /**
     * Cria a partir de uma quantia vinda de fora (comando, requisição HTTP), sem
     * arredondar: entrada com mais de 2 casas decimais é recusada, em vez de
     * virar outro valor em silêncio. {@link #of} com {@code HALF_EVEN} fica para
     * valores calculados internamente.
     *
     * @throws InvalidMoneyException se a quantia faltar, tiver mais de 2 casas decimais, tiver
     *         módulo maior ou igual a {@link #INPUT_LIMIT} ou o código não for ISO 4217
     */
    public static Money ofExact(BigDecimal amount, String currencyCode) {
        if (amount == null) {
            throw new InvalidMoneyException("quantia obrigatória");
        }
        if (amount.stripTrailingZeros().scale() > SCALE) {
            throw new InvalidMoneyException("quantia com mais de %d casas decimais".formatted(SCALE));
        }
        if (amount.abs().compareTo(INPUT_LIMIT) >= 0) {
            throw new InvalidMoneyException("quantia fora do limite de entrada");
        }
        return of(amount, currencyCode);
    }

    public static Money zero(Currency currency) {
        return new Money(BigDecimal.ZERO, currency);
    }

    public Money plus(Money other) {
        requireSameCurrency(other);
        return new Money(amount.add(other.amount), currency);
    }

    public Money minus(Money other) {
        requireSameCurrency(other);
        return new Money(amount.subtract(other.amount), currency);
    }

    /** Comparação pela quantia, independente da escala de entrada. */
    public boolean isGreaterThan(Money other) {
        requireSameCurrency(other);
        return amount.compareTo(other.amount) > 0;
    }

    public boolean isPositive() {
        return amount.signum() > 0;
    }

    public boolean isNegative() {
        return amount.signum() < 0;
    }

    private void requireSameCurrency(Money other) {
        if (other == null) {
            throw new InvalidMoneyException("valor da operação obrigatório");
        }
        if (!currency.equals(other.currency)) {
            throw new CurrencyMismatchException(currency, other.currency);
        }
    }

    public String currencyCode() {
        return currency.getCurrencyCode();
    }

    private static Currency currencyOf(String code) {
        if (code == null || !code.matches("[A-Z]{3}")) {
            throw new InvalidMoneyException("moeda deve ser um código ISO 4217 de três letras maiúsculas");
        }
        try {
            return Currency.getInstance(code);
        } catch (IllegalArgumentException unknown) {
            throw new InvalidMoneyException("moeda %s não existe no ISO 4217".formatted(code));
        }
    }

    @Override
    public String toString() {
        return amount.toPlainString() + " " + currencyCode();
    }
}
