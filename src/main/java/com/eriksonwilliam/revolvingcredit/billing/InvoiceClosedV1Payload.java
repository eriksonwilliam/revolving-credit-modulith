package com.eriksonwilliam.revolvingcredit.billing;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Stable JSON contract for the Kafka representation of {@link InvoiceClosed}.
 */
public record InvoiceClosedV1Payload(UUID invoiceId, UUID customerId, Instant cycleEnd, Total total,
        int purchaseCount, Instant occurredAt, int version) {

    public static InvoiceClosedV1Payload from(InvoiceClosed event) {
        return new InvoiceClosedV1Payload(event.invoiceId(), event.customerId(), event.cycleEnd(),
                new Total(event.total().amount(), event.total().currencyCode()), event.purchaseCount(),
                event.occurredAt(), event.version());
    }

    public record Total(BigDecimal amount, String currency) {
    }
}
