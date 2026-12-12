package com.eriksonwilliam.revolvingcredit.payment.domain;

/** Situação da fatura a pagar, derivada do valor pago. */
public enum PayableInvoiceStatus {
    /** Nada pago ainda. */
    OPEN,
    /** Parte paga, ainda há saldo. */
    PARTIALLY_PAID,
    /** Saldo zero, inclusive a fatura vazia. */
    PAID
}
