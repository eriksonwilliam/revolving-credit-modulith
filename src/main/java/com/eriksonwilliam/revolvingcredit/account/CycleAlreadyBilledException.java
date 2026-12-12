package com.eriksonwilliam.revolvingcredit.account;

import java.time.Instant;
import java.util.UUID;

/** O corte pedido não é posterior ao último corte já faturado na conta. */
public class CycleAlreadyBilledException extends RuntimeException {

    public CycleAlreadyBilledException(UUID customerId, Instant cycleEnd, Instant lastBilledCycleEnd) {
        super("Corte %s da conta do cliente %s não é posterior ao último corte faturado %s"
                .formatted(cycleEnd, customerId, lastBilledCycleEnd));
    }
}
