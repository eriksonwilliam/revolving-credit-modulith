package com.eriksonwilliam.revolvingcredit.notification.application;

import com.eriksonwilliam.revolvingcredit.notification.domain.NotificationKind;
import java.time.Instant;
import java.util.UUID;

/** Dados de um evento recebido, já traduzidos pelo adapter de entrada. */
public record RecordNotificationCommand(NotificationKind kind, UUID sourceId, UUID customerId, int eventVersion,
        Instant occurredAt) {
}
