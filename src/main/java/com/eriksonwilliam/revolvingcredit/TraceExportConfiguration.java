package com.eriksonwilliam.revolvingcredit;

import io.opentelemetry.sdk.trace.export.SpanExporter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.micrometer.tracing.opentelemetry.autoconfigure.SpanExporters;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Substitui a lista de exportadores do Boot por uma em que cada exportador passa
 * pelo {@link SanitizingSpanExporter}. O Boot só monta a própria lista quando não
 * há outra, então todo exportador (OTLP quando configurado, o de teste) sai saneado.
 */
@Configuration(proxyBeanMethods = false)
class TraceExportConfiguration {

    @Bean
    SpanExporters sanitizedSpanExporters(ObjectProvider<SpanExporter> spanExporters) {
        return SpanExporters.of(spanExporters.orderedStream().map(SanitizingSpanExporter::new).toList());
    }
}
