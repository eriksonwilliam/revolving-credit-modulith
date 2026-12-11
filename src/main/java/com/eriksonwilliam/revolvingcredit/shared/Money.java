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
 * <p>A escala é fixa em 2 mesmo para moedas com outra quantidade de casas
 * decimais no ISO 4217; ver limitações no ADR-001.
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

    public boolean isPositive() {
        return amount.signum() > 0;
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
