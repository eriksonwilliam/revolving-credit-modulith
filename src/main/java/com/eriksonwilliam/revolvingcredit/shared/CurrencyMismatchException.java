package com.eriksonwilliam.revolvingcredit.shared;

import java.util.Currency;

/** Operação entre valores de {@link Money} em moedas diferentes. */
public class CurrencyMismatchException extends RuntimeException {

    private final Currency expected;
    private final Currency actual;

    public CurrencyMismatchException(Currency expected, Currency actual) {
        super("Moedas diferentes: esperada %s, recebida %s".formatted(
                expected.getCurrencyCode(), actual.getCurrencyCode()));
        this.expected = expected;
        this.actual = actual;
    }

    public Currency expected() {
        return expected;
    }

    public Currency actual() {
        return actual;
    }
}
