package com.eriksonwilliam.revolvingcredit.notification.infrastructure;

import com.eriksonwilliam.revolvingcredit.notification.application.NotificationRepository;
import com.eriksonwilliam.revolvingcredit.notification.domain.Notification;
import java.sql.Timestamp;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Adapter PostgreSQL da porta {@link NotificationRepository}, com SQL parametrizado. */
class JdbcNotificationRepository implements NotificationRepository {

    private final JdbcClient jdbc;

    JdbcNotificationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean addIfAbsent(Notification notification) {
        return jdbc.sql("""
                insert into notification (kind, source_id, customer_id, event_version, occurred_at, recorded_at)
                values (:kind, :sourceId, :customerId, :eventVersion, :occurredAt, :recordedAt)
                on conflict (kind, source_id) do nothing
                """)
                .param("kind", notification.kind().name())
                .param("sourceId", notification.sourceId())
                .param("customerId", notification.customerId())
                .param("eventVersion", notification.eventVersion())
                .param("occurredAt", Timestamp.from(notification.occurredAt()))
                .param("recordedAt", Timestamp.from(notification.recordedAt()))
                .update() == 1;
    }
}
