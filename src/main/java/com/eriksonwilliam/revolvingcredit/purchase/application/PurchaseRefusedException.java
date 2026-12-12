package com.eriksonwilliam.revolvingcredit.purchase.application;

/**
 * Compra recusada. Nada foi gravado: nem compra, nem reserva.
 *
 * <p>Traduz as recusas da API do {@code account} para um erro do próprio
 * módulo, para que quem chama a compra não dependa dos tipos de outro módulo.
 */
public class PurchaseRefusedException extends RuntimeException {

    public enum Reason {
        INSUFFICIENT_AVAILABLE_LIMIT,
        ACCOUNT_NOT_FOUND,
        CURRENCY_MISMATCH
    }

    private final Reason reason;

    public PurchaseRefusedException(Reason reason, Throwable cause) {
        super("Compra recusada: " + reason, cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
