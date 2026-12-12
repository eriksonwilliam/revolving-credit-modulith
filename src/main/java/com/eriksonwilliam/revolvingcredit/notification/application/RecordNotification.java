package com.eriksonwilliam.revolvingcredit.notification.application;

import com.eriksonwilliam.revolvingcredit.notification.domain.Notification;
import java.time.Clock;

/**
 * Caso de uso: registrar a notificação de um fato publicado por outro módulo.
 *
 * <p>Idempotente: a entrega é pelo menos uma vez, e a reentrega do mesmo evento
 * não duplica nem altera o registro.
 */
public class RecordNotification {

    private final NotificationRepository repository;
    private final Clock clock;

    public RecordNotification(NotificationRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /** @return {@code true} se registrou; {@code false} se o mesmo fato já estava registrado */
    public boolean execute(RecordNotificationCommand command) {
        return repository.addIfAbsent(new Notification(command.kind(), command.sourceId(), command.customerId(),
                command.eventVersion(), command.occurredAt(), clock.instant()));
    }
}
