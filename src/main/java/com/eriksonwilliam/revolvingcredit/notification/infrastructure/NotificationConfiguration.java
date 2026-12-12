package com.eriksonwilliam.revolvingcredit.notification.infrastructure;

import com.eriksonwilliam.revolvingcredit.notification.application.NotificationRepository;
import com.eriksonwilliam.revolvingcredit.notification.application.RecordNotification;
import java.time.Clock;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Liga o caso de uso às implementações de infraestrutura. */
@Configuration(proxyBeanMethods = false)
class NotificationConfiguration {

    // TIMESTAMPTZ guarda microssegundos; relógio na mesma precisão evita que o
    // instante lido do banco difira do gravado.
    private static final Clock CLOCK = Clock.tick(Clock.systemUTC(), Duration.ofNanos(1_000));

    @Bean
    JdbcNotificationRepository notificationRepository(JdbcClient jdbc) {
        return new JdbcNotificationRepository(jdbc);
    }

    @Bean
    RecordNotification recordNotification(NotificationRepository repository) {
        return new RecordNotification(repository, CLOCK);
    }

    @Bean
    NotificationListener notificationListener(RecordNotification recordNotification) {
        return new NotificationListener(recordNotification);
    }
}
