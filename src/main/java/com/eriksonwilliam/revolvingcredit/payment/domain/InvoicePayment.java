package com.eriksonwilliam.revolvingcredit.payment.domain;

import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Pagamento feito sobre uma fatura a pagar.
 *
 * @param id identificador do pagamento; é também o id da baixa no {@code account}
 * @param idempotencyKey chave enviada por quem paga; a mesma chave nunca gera dois pagamentos
 * @param invoiceId fatura paga
 * @param amount valor pago, maior que zero (validado aqui, antes de qualquer gravação)
 * @param paidAt instante do pagamento
 */
public record InvoicePayment(UUID id, UUID idempotencyKey, UUID invoiceId, Money amount, Instant paidAt) {

    public InvoicePayment {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(invoiceId, "invoiceId");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(paidAt, "paidAt");
        if (!amount.isPositive()) {
            throw new InvalidPayableInvoiceException("amount", "deve ser maior que zero");
        }
    }

    /** Mesmo pedido: mesma fatura e mesmo valor na mesma moeda. */
    public boolean sameRequestAs(UUID otherInvoiceId, Money otherAmount) {
        return invoiceId.equals(otherInvoiceId) && amount.equals(otherAmount);
    }
}
