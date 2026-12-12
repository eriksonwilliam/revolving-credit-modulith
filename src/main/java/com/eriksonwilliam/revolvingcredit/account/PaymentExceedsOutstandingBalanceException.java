package com.eriksonwilliam.revolvingcredit.account;

import java.util.UUID;

/** O valor pago é maior que o saldo devedor da conta: não há saldo credor. */
public class PaymentExceedsOutstandingBalanceException extends RuntimeException {

    public PaymentExceedsOutstandingBalanceException(UUID customerId) {
        super("Pagamento maior que o saldo devedor da conta do cliente %s".formatted(customerId));
    }
}
