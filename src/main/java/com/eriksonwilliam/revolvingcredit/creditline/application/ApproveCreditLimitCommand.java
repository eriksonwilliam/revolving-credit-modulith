package com.eriksonwilliam.revolvingcredit.creditline.application;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Dados brutos de entrada; a validação acontece em {@code Money} e no agregado.
 *
 * @param customerId cliente cuja linha será aprovada
 * @param amount limite decidido por quem chama
 * @param currency código ISO 4217 do limite
 */
public record ApproveCreditLimitCommand(UUID customerId, BigDecimal amount, String currency) {
}
