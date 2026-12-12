package com.eriksonwilliam.revolvingcredit.payment.domain;

import java.util.UUID;

/** O valor pago é maior que o saldo da fatura: não há saldo credor nesta versão. */
public class PaymentExceedsInvoiceBalanceException extends RuntimeException {

    public PaymentExceedsInvoiceBalanceException(UUID invoiceId) {
        super("Pagamento maior que o saldo da fatura %s".formatted(invoiceId));
    }
}
