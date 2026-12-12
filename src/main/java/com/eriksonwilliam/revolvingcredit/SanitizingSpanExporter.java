package com.eriksonwilliam.revolvingcredit;

import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.data.DelegatingSpanData;
import io.opentelemetry.sdk.trace.data.EventData;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.data.StatusData;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Exportador que tira do span a mensagem e a pilha de exceção antes de entregá-lo.
 *
 * <p>Quem registra erro no span (o span de módulo do Modulith, o handler de tracing
 * do Micrometer) grava a mensagem e a pilha inteira, causas incluídas. A causa pode
 * ser o detalhe do PostgreSQL com o valor da chave duplicada, ou seja, o e-mail do
 * cliente. Sanear na saída cobre qualquer exceção, de qualquer origem, sem depender
 * de cada lançador lembrar de não carregar dado. Fica o tipo da exceção e o código
 * de status, que bastam para achar o log correspondente pelo trace id.
 */
final class SanitizingSpanExporter implements SpanExporter {

    static final Set<String> REMOVED_EVENT_ATTRIBUTES = Set.of("exception.message", "exception.stacktrace");

    private final SpanExporter delegate;

    SanitizingSpanExporter(SpanExporter delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public CompletableResultCode export(Collection<SpanData> spans) {
        return delegate.export(spans.stream().map(SanitizingSpanExporter::sanitize).toList());
    }

    @Override
    public CompletableResultCode flush() {
        return delegate.flush();
    }

    @Override
    public CompletableResultCode shutdown() {
        return delegate.shutdown();
    }

    @Override
    public String toString() {
        return "SanitizingSpanExporter{" + delegate + "}";
    }

    static SpanData sanitize(SpanData span) {
        return new DelegatingSpanData(span) {

            @Override
            public StatusData getStatus() {
                return StatusData.create(super.getStatus().getStatusCode(), "");
            }

            @Override
            public List<EventData> getEvents() {
                return super.getEvents().stream().map(SanitizingSpanExporter::sanitize).toList();
            }
        };
    }

    private static EventData sanitize(EventData event) {
        var attributes = event.getAttributes().toBuilder()
                .removeIf(key -> REMOVED_EVENT_ATTRIBUTES.contains(key.getKey()))
                .build();
        return EventData.create(event.getEpochNanos(), event.getName(), attributes);
    }

    /** Só para o teste ler o exportador embrulhado. */
    SpanExporter delegate() {
        return delegate;
    }
}
