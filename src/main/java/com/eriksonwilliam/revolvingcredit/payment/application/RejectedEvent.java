package com.eriksonwilliam.revolvingcredit.payment.application;

import java.time.Instant;
import java.util.UUID;

/**
 * Evento recusado na entrada, guardado para auditoria em vez de ficar falhando.
 *
 * @param eventType nome simples do tipo do evento
 * @param sourceId identificador de origem do evento (por exemplo, o id da fatura)
 * @param reason motivo da recusa, sem dados pessoais
 * @param rejectedAt instante da recusa
 */
public record RejectedEvent(String eventType, UUID sourceId, String reason, Instant rejectedAt) {
}
