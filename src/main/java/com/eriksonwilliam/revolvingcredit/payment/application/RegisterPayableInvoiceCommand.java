package com.eriksonwilliam.revolvingcredit.payment.application;

import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.time.Instant;
import java.util.UUID;

/**
 * Dados de uma fatura fechada, já traduzidos do evento do {@code billing}.
 *
 * @param eventVersion versão do contrato do evento de origem
 */
public record RegisterPayableInvoiceCommand(UUID invoiceId, UUID customerId, Instant cycleEnd, Money total,
        int purchaseCount, Instant closedAt, int eventVersion) {
}
