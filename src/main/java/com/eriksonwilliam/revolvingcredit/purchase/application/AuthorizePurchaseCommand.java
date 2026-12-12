package com.eriksonwilliam.revolvingcredit.purchase.application;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Dados brutos de entrada; a validação acontece em {@code Money} e no agregado.
 *
 * @param customerId cliente que compra
 * @param amount valor da compra
 * @param currency código ISO 4217
 */
public record AuthorizePurchaseCommand(UUID customerId, BigDecimal amount, String currency) {
}
