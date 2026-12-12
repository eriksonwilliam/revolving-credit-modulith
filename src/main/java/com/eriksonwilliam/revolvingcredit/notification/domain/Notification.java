package com.eriksonwilliam.revolvingcredit.notification.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Registro de uma notificação ao titular. Guarda só identificadores e instantes:
 * nenhum dado pessoal, nenhum valor e nenhum texto de mensagem, porque não há
 * envio real nesta versão.
 *
 * @param kind fato que originou a notificação
 * @param sourceId id do fato na origem (linha de crédito, fatura ou pagamento);
 *     com {@code kind}, é a chave de idempotência
 * @param customerId cliente a notificar
 * @param eventVersion versão do contrato do evento recebido, para auditoria
 * @param occurredAt instante do fato, como publicado pela origem
 * @param recordedAt instante do registro
 */
public record Notification(NotificationKind kind, UUID sourceId, UUID customerId, int eventVersion,
        Instant occurredAt, Instant recordedAt) {

    public Notification {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(sourceId, "sourceId");
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(recordedAt, "recordedAt");
    }
}
