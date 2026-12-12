package com.eriksonwilliam.revolvingcredit.payment.application;

import com.eriksonwilliam.revolvingcredit.payment.domain.PayableInvoiceStatus;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.time.Instant;
import java.util.UUID;

/**
 * Resultado de um pagamento.
 *
 * @param replayed {@code true} se a chave já tinha sido usada com os mesmos dados e nada foi baixado agora
 * @param remaining saldo atual da fatura
 * @param status situação atual da fatura
 */
public record PaymentResult(UUID paymentId, UUID invoiceId, Money amount, Instant paidAt, Money remaining,
        PayableInvoiceStatus status, boolean replayed) {
}
