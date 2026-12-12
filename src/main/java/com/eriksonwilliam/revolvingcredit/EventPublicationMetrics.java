package com.eriksonwilliam.revolvingcredit;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.util.Arrays;
import java.util.Locale;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.events.EventPublication;

/**
 * Publicações de evento ainda não concluídas no Event Publication Registry, por
 * status. Fica no pacote raiz porque o registro é do Spring Modulith, não de um
 * módulo de domínio.
 *
 * <p>Cada leitura do gauge faz uma contagem em {@code event_publication}. A
 * tabela só cresce com publicações concluídas (modo {@code update}); a consulta
 * filtra pelo status, e o volume desta fase não pede índice.
 */
@Configuration(proxyBeanMethods = false)
class EventPublicationMetrics {

    static final String PENDING_METRIC = "credit.events.publications.pending";

    @Bean
    MeterBinder pendingEventPublications(JdbcClient jdbc) {
        return registry -> Arrays.stream(EventPublication.Status.values())
                .filter(status -> status != EventPublication.Status.COMPLETED)
                .forEach(status -> Gauge.builder(PENDING_METRIC, () -> jdbc
                                .sql("select count(*) from event_publication where status = :status")
                                .param("status", status.name())
                                .query(Long.class).single())
                        .description("Publicações de evento ainda não concluídas, por status")
                        .baseUnit("publications")
                        .tag("status", status.name().toLowerCase(Locale.ROOT))
                        .register(registry));
    }
}
