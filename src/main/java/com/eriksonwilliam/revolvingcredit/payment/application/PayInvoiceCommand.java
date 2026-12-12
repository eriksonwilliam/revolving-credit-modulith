package com.eriksonwilliam.revolvingcredit.payment.application;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Pedido de pagamento de uma fatura.
 *
 * @param idempotencyKey chave enviada por quem paga; repetir a chave com os mesmos dados não paga duas vezes
 * @param invoiceId fatura a pagar
 * @param amount valor exato, com no máximo 2 casas decimais
 * @param currency código ISO 4217
 */
public record PayInvoiceCommand(UUID idempotencyKey, UUID invoiceId, BigDecimal amount, String currency) {
}
