package com.eriksonwilliam.revolvingcredit.notification.domain;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NotificationTest {

    private static final Instant AGORA = Instant.parse("2026-03-01T00:00:00Z");
    private static final UUID ORIGEM = new UUID(0, 1);
    private static final UUID CLIENTE = new UUID(0, 2);

    @Test
    void camposObrigatorios() {
        var tipo = NotificationKind.INVOICE_CLOSED;

        assertThatThrownBy(() -> new Notification(null, ORIGEM, CLIENTE, 1, AGORA, AGORA))
                .isInstanceOf(NullPointerException.class).hasMessage("kind");
        assertThatThrownBy(() -> new Notification(tipo, null, CLIENTE, 1, AGORA, AGORA))
                .isInstanceOf(NullPointerException.class).hasMessage("sourceId");
        assertThatThrownBy(() -> new Notification(tipo, ORIGEM, null, 1, AGORA, AGORA))
                .isInstanceOf(NullPointerException.class).hasMessage("customerId");
        assertThatThrownBy(() -> new Notification(tipo, ORIGEM, CLIENTE, 1, null, AGORA))
                .isInstanceOf(NullPointerException.class).hasMessage("occurredAt");
        assertThatThrownBy(() -> new Notification(tipo, ORIGEM, CLIENTE, 1, AGORA, null))
                .isInstanceOf(NullPointerException.class).hasMessage("recordedAt");
    }
}
