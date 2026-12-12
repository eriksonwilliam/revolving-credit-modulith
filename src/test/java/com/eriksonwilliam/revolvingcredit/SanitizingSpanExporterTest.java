package com.eriksonwilliam.revolvingcredit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import java.util.Collection;
import java.util.List;
import org.junit.jupiter.api.Test;

class SanitizingSpanExporterTest {

    private final InMemorySpanExporter destino = InMemorySpanExporter.create();
    private final SanitizingSpanExporter exportador = new SanitizingSpanExporter(destino);

    private SpanData exportar(java.util.function.Consumer<io.opentelemetry.api.trace.Span> preencher) {
        // Fechar o provider desliga o destino, que descarta o que guardou: lê antes.
        try (var provider = SdkTracerProvider.builder()
                .addSpanProcessor(SimpleSpanProcessor.create(exportador)).build()) {
            var span = provider.get("teste").spanBuilder("operacao").startSpan();
            preencher.accept(span);
            span.end();
            return destino.getFinishedSpanItems().getFirst();
        }
    }

    @Test
    void eventoDeExcecaoPerdeMensagemEPilhaEMantemOTipo() {
        var causa = new IllegalArgumentException("Key (email)=(fulano@example.com) already exists");
        var span = exportar(s -> s.recordException(new IllegalStateException("cliente fulano@example.com", causa)));

        var evento = span.getEvents().getFirst();
        assertThat(evento.getName()).isEqualTo("exception");
        assertThat(evento.getAttributes().asMap()).containsOnlyKeys(AttributeKey.stringKey("exception.type"));
        assertThat(evento.getAttributes().get(AttributeKey.stringKey("exception.type")))
                .isEqualTo(IllegalStateException.class.getName());
        assertThat(evento.getTotalAttributeCount()).isOne();
        assertThat(span.toString()).doesNotContain("fulano");
    }

    @Test
    void statusDeErroPerdeADescricaoEMantemOCodigo() {
        var span = exportar(s -> s.setStatus(StatusCode.ERROR, "documento DOC123 inválido"));

        assertThat(span.getStatus().getStatusCode()).isEqualTo(StatusCode.ERROR);
        assertThat(span.getStatus().getDescription()).isEmpty();
    }

    @Test
    void restoDoSpanPassaIntacto() {
        var span = exportar(s -> {
            s.setAttribute("customer.id", "1f0c2b4e-0000-4000-8000-000000000001");
            s.addEvent("outro", Attributes.of(AttributeKey.stringKey("chave"), "valor"));
        });

        assertThat(span.getName()).isEqualTo("operacao");
        assertThat(span.getAttributes().get(AttributeKey.stringKey("customer.id")))
                .isEqualTo("1f0c2b4e-0000-4000-8000-000000000001");
        assertThat(span.getStatus().getStatusCode()).isEqualTo(StatusCode.UNSET);
        assertThat(span.getEvents().getFirst().getAttributes().get(AttributeKey.stringKey("chave"))).isEqualTo("valor");
    }

    @Test
    void flushEShutdownVaoParaODestino() {
        var chamadas = new java.util.ArrayList<String>();
        var registrador = new SpanExporter() {
            @Override
            public CompletableResultCode export(Collection<SpanData> spans) {
                chamadas.add("export");
                return CompletableResultCode.ofSuccess();
            }

            @Override
            public CompletableResultCode flush() {
                chamadas.add("flush");
                return CompletableResultCode.ofSuccess();
            }

            @Override
            public CompletableResultCode shutdown() {
                chamadas.add("shutdown");
                return CompletableResultCode.ofSuccess();
            }

            @Override
            public String toString() {
                return "registrador";
            }
        };
        var saneado = new SanitizingSpanExporter(registrador);

        assertThat(saneado.export(List.of()).isSuccess()).isTrue();
        assertThat(saneado.flush().isSuccess()).isTrue();
        assertThat(saneado.shutdown().isSuccess()).isTrue();
        assertThat(chamadas).containsExactly("export", "flush", "shutdown");
        assertThat(saneado.delegate()).isSameAs(registrador);
        assertThat(saneado).hasToString("SanitizingSpanExporter{registrador}");
    }

    @Test
    void destinoNuloEhRecusado() {
        assertThatNullPointerException().isThrownBy(() -> new SanitizingSpanExporter(null));
    }
}
