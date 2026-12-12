package com.eriksonwilliam.revolvingcredit.billing.domain;

import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Compra cobrada na fatura.
 *
 * @param purchaseId identificador da compra (o mesmo da reserva no {@code account})
 * @param amount valor da compra, maior que zero
 * @param purchasedAt instante da compra, anterior ao corte
 */
public record InvoiceLine(UUID purchaseId, Money amount, Instant purchasedAt) {

    public InvoiceLine {
        Objects.requireNonNull(purchaseId, "purchaseId");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(purchasedAt, "purchasedAt");
        if (!amount.isPositive()) {
            throw new InvalidInvoiceDataException("amount", "deve ser maior que zero");
        }
    }
}
