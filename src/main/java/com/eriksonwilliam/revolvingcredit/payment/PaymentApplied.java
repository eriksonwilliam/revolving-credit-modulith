package com.eriksonwilliam.revolvingcredit.payment;

import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Contrato público: um pagamento foi aplicado a uma fatura e baixado do saldo
 * devedor da conta.
 *
 * <p>Publicado uma única vez por pagamento, na mesma transação da baixa. A
 * repetição da mesma chave de idempotência não publica de novo. Não carrega
 * dados pessoais.
 *
 * <p>Evolução: mudanças só aditivas. Uma mudança incompatível vira um novo
 * {@code version}, e consumidores devem recusar versões que não conhecem.
 *
 * @param paymentId identificador do pagamento; chave de idempotência dos consumidores
 * @param invoiceId fatura paga
 * @param customerId cliente
 * @param amount valor pago
 * @param remaining saldo da fatura depois do pagamento
 * @param fullyPaid {@code true} se a fatura ficou quitada
 * @param occurredAt instante do pagamento, em UTC
 * @param version versão do contrato
 */
public record PaymentApplied(UUID paymentId, UUID invoiceId, UUID customerId, Money amount, Money remaining,
        boolean fullyPaid, Instant occurredAt, int version) {

    public static final int CURRENT_VERSION = 1;

    public PaymentApplied {
        Objects.requireNonNull(paymentId, "paymentId");
        Objects.requireNonNull(invoiceId, "invoiceId");
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(remaining, "remaining");
        Objects.requireNonNull(occurredAt, "occurredAt");
    }

    public PaymentApplied(UUID paymentId, UUID invoiceId, UUID customerId, Money amount, Money remaining,
            boolean fullyPaid, Instant occurredAt) {
        this(paymentId, invoiceId, customerId, amount, remaining, fullyPaid, occurredAt, CURRENT_VERSION);
    }
}
