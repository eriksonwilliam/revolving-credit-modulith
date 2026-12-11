package com.eriksonwilliam.revolvingcredit.shared;

/** Quantia ou moeda rejeitada na construção de {@link Money}. */
public class InvalidMoneyException extends RuntimeException {

    public InvalidMoneyException(String reason) {
        super("Valor monetário inválido: " + reason);
    }
}
