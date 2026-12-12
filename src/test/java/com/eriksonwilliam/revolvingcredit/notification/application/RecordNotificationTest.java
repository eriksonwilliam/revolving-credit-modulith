package com.eriksonwilliam.revolvingcredit.notification.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.eriksonwilliam.revolvingcredit.notification.domain.Notification;
import com.eriksonwilliam.revolvingcredit.notification.domain.NotificationKind;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RecordNotificationTest {

    private static final Instant FATO = Instant.parse("2026-03-01T00:00:00Z");
    private static final Instant AGORA = Instant.parse("2026-03-01T00:00:05Z");
    private static final UUID ORIGEM = new UUID(0, 1);
    private static final UUID CLIENTE = new UUID(0, 2);

    /** Fake com a mesma unicidade da tabela: (tipo, origem). */
    private static final class InMemoryNotifications implements NotificationRepository {

        final Map<List<Object>, Notification> gravadas = new LinkedHashMap<>();

        @Override
        public boolean addIfAbsent(Notification notification) {
            return gravadas.putIfAbsent(List.of(notification.kind(), notification.sourceId()), notification) == null;
        }
    }

    private final InMemoryNotifications repositorio = new InMemoryNotifications();
    private final RecordNotification registrar = new RecordNotification(repositorio, Clock.fixed(AGORA, ZoneOffset.UTC));

    private static RecordNotificationCommand comando(NotificationKind tipo, UUID cliente) {
        return new RecordNotificationCommand(tipo, ORIGEM, cliente, 1, FATO);
    }

    @Test
    void registraOFatoComOInstanteDoRegistro() {
        assertThat(registrar.execute(comando(NotificationKind.PAYMENT_APPLIED, CLIENTE))).isTrue();

        assertThat(repositorio.gravadas.values()).containsExactly(
                new Notification(NotificationKind.PAYMENT_APPLIED, ORIGEM, CLIENTE, 1, FATO, AGORA));
    }

    @Test
    void reentregaDoMesmoFatoNaoDuplicaNemAltera() {
        registrar.execute(comando(NotificationKind.INVOICE_CLOSED, CLIENTE));

        assertThat(registrar.execute(comando(NotificationKind.INVOICE_CLOSED, new UUID(0, 9)))).isFalse();

        assertThat(repositorio.gravadas.values()).singleElement()
                .extracting(Notification::customerId).isEqualTo(CLIENTE);
    }

    @Test
    void mesmaOrigemEmTiposDiferentesSaoNotificacoesDistintas() {
        for (var tipo : NotificationKind.values()) {
            assertThat(registrar.execute(comando(tipo, CLIENTE))).isTrue();
        }

        assertThat(repositorio.gravadas).hasSize(NotificationKind.values().length);
    }
}
