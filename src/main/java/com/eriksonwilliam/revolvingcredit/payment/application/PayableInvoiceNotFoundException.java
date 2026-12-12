package com.eriksonwilliam.revolvingcredit.payment.application;

import java.util.UUID;

/** Não há fatura a pagar com esse id: ela não existe ou o fechamento ainda não chegou ao payment. */
public class PayableInvoiceNotFoundException extends RuntimeException {

    public PayableInvoiceNotFoundException(UUID invoiceId) {
        super("Fatura a pagar %s não encontrada".formatted(invoiceId));
    }
}
