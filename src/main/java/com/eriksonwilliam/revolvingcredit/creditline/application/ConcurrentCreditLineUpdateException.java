package com.eriksonwilliam.revolvingcredit.creditline.application;

import java.util.UUID;

/** A linha foi alterada por outra transação entre a leitura e a gravação. */
public class ConcurrentCreditLineUpdateException extends RuntimeException {

    public ConcurrentCreditLineUpdateException(UUID creditLineId) {
        super("Linha de crédito %s foi alterada por outra operação".formatted(creditLineId));
    }
}
