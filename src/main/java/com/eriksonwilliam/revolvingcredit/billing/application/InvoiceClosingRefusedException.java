package com.eriksonwilliam.revolvingcredit.billing.application;

/**
 * Fechamento recusado. Nada foi gravado: nem fatura, nem faturamento na conta,
 * nem evento.
 *
 * <p>Traduz as recusas da API do {@code account} para um erro do próprio
 * módulo, para que quem pede o fechamento não dependa dos tipos de outro módulo.
 */
public class InvoiceClosingRefusedException extends RuntimeException {

    public enum Reason {
        /** O corte é posterior ao instante do fechamento: o ciclo ainda não terminou. */
        CYCLE_END_IN_FUTURE,
        /** O corte não é posterior ao último corte fechado do cliente. */
        CYCLE_END_NOT_AFTER_LAST_CLOSED,
        ACCOUNT_NOT_FOUND
    }

    private final Reason reason;

    public InvoiceClosingRefusedException(Reason reason, Throwable cause) {
        super("Fechamento de fatura recusado: " + reason, cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
