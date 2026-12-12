package com.eriksonwilliam.revolvingcredit.purchase.domain;

import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Agregado raiz da compra autorizada.
 *
 * <p>Invariantes: identificador, cliente, valor, situação e data sempre
 * presentes; valor maior que zero. O cliente é referenciado só pelo
 * identificador; este módulo não conhece o agregado de conta.
 *
 * <p>Igualdade pelo identificador.
 */
public final class Purchase {

    private final PurchaseId id;
    private final UUID customerId;
    private final Money amount;
    private final PurchaseStatus status;
    private final Instant authorizedAt;

    private Purchase(PurchaseId id, UUID customerId, Money amount, PurchaseStatus status, Instant authorizedAt) {
        this.id = Objects.requireNonNull(id, "id");
        if (customerId == null) {
            throw new InvalidPurchaseDataException("customerId", "obrigatório");
        }
        this.customerId = customerId;
        this.amount = Objects.requireNonNull(amount, "amount");
        this.status = Objects.requireNonNull(status, "status");
        this.authorizedAt = Objects.requireNonNull(authorizedAt, "authorizedAt");
        if (!amount.isPositive()) {
            throw new InvalidPurchaseDataException("amount", "deve ser maior que zero");
        }
    }

    /** Registra a compra como autorizada; o chamador garante que o limite foi reservado. */
    public static Purchase authorize(PurchaseId id, UUID customerId, Money amount, Instant now) {
        return new Purchase(id, customerId, amount, PurchaseStatus.AUTHORIZED, now);
    }

    public static Purchase restore(PurchaseId id, UUID customerId, Money amount, PurchaseStatus status,
            Instant authorizedAt) {
        return new Purchase(id, customerId, amount, status, authorizedAt);
    }

    public PurchaseId id() {
        return id;
    }

    public UUID customerId() {
        return customerId;
    }

    public Money amount() {
        return amount;
    }

    public PurchaseStatus status() {
        return status;
    }

    public Instant authorizedAt() {
        return authorizedAt;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Purchase that && id.equals(that.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return "Purchase[id=%s, status=%s]".formatted(id.value(), status);
    }
}
