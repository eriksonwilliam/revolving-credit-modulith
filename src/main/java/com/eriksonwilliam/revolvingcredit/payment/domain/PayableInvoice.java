package com.eriksonwilliam.revolvingcredit.payment.domain;

import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Agregado raiz: fatura a pagar, registrada a partir do fechamento.
 *
 * <p>Invariantes: identificadores, corte e instantes presentes; valor devido
 * nunca negativo (zero numa fatura vazia); quantidade de compras nunca negativa;
 * valor pago entre zero e o valor devido, na mesma moeda. A moeda é ISO 4217
 * por construção de {@link Money}.
 *
 * <p>Pagamento total ou parcial; acima do saldo é recusado. Não há saldo
 * credor, vencimento, pagamento mínimo nem encargo.
 *
 * <p>Igualdade pelo id da fatura.
 */
public final class PayableInvoice {

    private final UUID invoiceId;
    private final UUID customerId;
    private final Instant cycleEnd;
    private final Money amountDue;
    private final int purchaseCount;
    private final Instant closedAt;
    private final Instant registeredAt;
    private Money amountPaid;

    private PayableInvoice(UUID invoiceId, UUID customerId, Instant cycleEnd, Money amountDue, int purchaseCount,
            Instant closedAt, Instant registeredAt, Money amountPaid) {
        if (invoiceId == null) {
            throw new InvalidPayableInvoiceException("invoiceId", "obrigatório");
        }
        if (customerId == null) {
            throw new InvalidPayableInvoiceException("customerId", "obrigatório");
        }
        this.invoiceId = invoiceId;
        this.customerId = customerId;
        this.cycleEnd = Objects.requireNonNull(cycleEnd, "cycleEnd");
        this.amountDue = Objects.requireNonNull(amountDue, "amountDue");
        this.closedAt = Objects.requireNonNull(closedAt, "closedAt");
        this.registeredAt = Objects.requireNonNull(registeredAt, "registeredAt");
        this.amountPaid = Objects.requireNonNull(amountPaid, "amountPaid");
        this.purchaseCount = purchaseCount;
        if (amountDue.isNegative()) {
            throw new InvalidPayableInvoiceException("amountDue", "não pode ser negativo");
        }
        if (purchaseCount < 0) {
            throw new InvalidPayableInvoiceException("purchaseCount", "não pode ser negativa");
        }
        if (amountPaid.isNegative() || amountPaid.isGreaterThan(amountDue)) {
            throw new InvalidPayableInvoiceException("amountPaid", "deve estar entre zero e o valor devido");
        }
    }

    /** Registra a fatura fechada, sem nada pago. */
    public static PayableInvoice register(UUID invoiceId, UUID customerId, Instant cycleEnd, Money amountDue,
            int purchaseCount, Instant closedAt, Instant registeredAt) {
        Objects.requireNonNull(amountDue, "amountDue");
        return new PayableInvoice(invoiceId, customerId, cycleEnd, amountDue, purchaseCount, closedAt, registeredAt,
                Money.zero(amountDue.currency()));
    }

    /** Reconstrói uma fatura a pagar já persistida. */
    public static PayableInvoice restore(UUID invoiceId, UUID customerId, Instant cycleEnd, Money amountDue,
            int purchaseCount, Instant closedAt, Instant registeredAt, Money amountPaid) {
        return new PayableInvoice(invoiceId, customerId, cycleEnd, amountDue, purchaseCount, closedAt, registeredAt,
                amountPaid);
    }

    /**
     * Paga parte ou todo o saldo da fatura.
     *
     * @throws InvalidPayableInvoiceException se o valor não for maior que zero
     * @throws com.eriksonwilliam.revolvingcredit.shared.CurrencyMismatchException se a moeda não for a da fatura
     * @throws PaymentExceedsInvoiceBalanceException se o valor for maior que o saldo da fatura
     */
    public InvoicePayment pay(UUID paymentId, UUID idempotencyKey, Money amount, Instant now) {
        Objects.requireNonNull(amount, "amount");
        if (amount.isGreaterThan(remaining())) {
            throw new PaymentExceedsInvoiceBalanceException(invoiceId);
        }
        var payment = new InvoicePayment(paymentId, idempotencyKey, invoiceId, amount, now);
        amountPaid = amountPaid.plus(amount);
        return payment;
    }

    public Money remaining() {
        return amountDue.minus(amountPaid);
    }

    public PayableInvoiceStatus status() {
        if (!remaining().isPositive()) {
            return PayableInvoiceStatus.PAID;
        }
        return amountPaid.isPositive() ? PayableInvoiceStatus.PARTIALLY_PAID : PayableInvoiceStatus.OPEN;
    }

    public UUID invoiceId() {
        return invoiceId;
    }

    public UUID customerId() {
        return customerId;
    }

    public Instant cycleEnd() {
        return cycleEnd;
    }

    public Money amountDue() {
        return amountDue;
    }

    public int purchaseCount() {
        return purchaseCount;
    }

    public Instant closedAt() {
        return closedAt;
    }

    public Instant registeredAt() {
        return registeredAt;
    }

    public Money amountPaid() {
        return amountPaid;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof PayableInvoice that && invoiceId.equals(that.invoiceId);
    }

    @Override
    public int hashCode() {
        return invoiceId.hashCode();
    }

    @Override
    public String toString() {
        return "PayableInvoice[invoiceId=%s]".formatted(invoiceId);
    }
}
