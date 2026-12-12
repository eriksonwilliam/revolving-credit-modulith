package com.eriksonwilliam.revolvingcredit.payment.domain;

import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Fatura a pagar, como recebida do fechamento.
 *
 * <p>Invariantes: identificadores, corte e instantes presentes; valor devido
 * nunca negativo (zero numa fatura vazia); quantidade de compras nunca negativa.
 * A moeda é ISO 4217 por construção de {@link Money}.
 *
 * <p>Só registro: nenhuma operação de pagamento existe nesta versão.
 *
 * @param invoiceId identificador da fatura no {@code billing}; chave de idempotência
 * @param customerId cliente devedor
 * @param cycleEnd corte do ciclo faturado
 * @param amountDue valor devido, igual ao total da fatura
 * @param purchaseCount quantidade de compras na fatura
 * @param closedAt instante do fechamento da fatura
 * @param registeredAt instante em que o {@code payment} registrou a fatura
 */
public record PayableInvoice(UUID invoiceId, UUID customerId, Instant cycleEnd, Money amountDue, int purchaseCount,
        Instant closedAt, Instant registeredAt) {

    public PayableInvoice {
        if (invoiceId == null) {
            throw new InvalidPayableInvoiceException("invoiceId", "obrigatório");
        }
        if (customerId == null) {
            throw new InvalidPayableInvoiceException("customerId", "obrigatório");
        }
        Objects.requireNonNull(cycleEnd, "cycleEnd");
        Objects.requireNonNull(amountDue, "amountDue");
        Objects.requireNonNull(closedAt, "closedAt");
        Objects.requireNonNull(registeredAt, "registeredAt");
        if (amountDue.isNegative()) {
            throw new InvalidPayableInvoiceException("amountDue", "não pode ser negativo");
        }
        if (purchaseCount < 0) {
            throw new InvalidPayableInvoiceException("purchaseCount", "não pode ser negativa");
        }
    }
}
