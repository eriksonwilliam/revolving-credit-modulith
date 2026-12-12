package com.eriksonwilliam.revolvingcredit.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.MeterRegistry;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

/** O actuator expõe só health e metrics, e nada é exportado sem endpoint OTLP configurado. */
class ActuatorExposureIT extends ApiIntegrationTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void indiceDoActuatorListaSoHealthEMetrics() {
        var links = get("/actuator").json().get("_links");

        assertThat(links.propertyNames()).containsExactlyInAnyOrder(
                "self", "health", "health-path", "metrics", "metrics-requiredMetricName");
    }

    @Test
    void probesDeVidaEProntidaoRespondemSemDetalhes() {
        var vida = get("/actuator/health/liveness");
        var prontidao = get("/actuator/health/readiness");

        assertThat(vida.status()).isEqualTo(200);
        assertThat(vida.json().get("status").asString()).isEqualTo("UP");
        assertThat(prontidao.status()).isEqualTo(200);
        assertThat(prontidao.json().get("status").asString()).isEqualTo("UP");
        assertThat(get("/actuator/health").json().has("components")).isFalse();
    }

    @Test
    void metricsListaOsMedidores() {
        get("/actuator/health");

        var metrics = get("/actuator/metrics");

        assertThat(metrics.status()).isEqualTo(200);
        assertThat(metrics.json().get("names").toString()).contains("http.server.requests");
    }

    @ParameterizedTest
    @ValueSource(strings = {"env", "beans", "heapdump", "loggers", "modulith", "prometheus", "configprops",
        "threaddump", "mappings", "info", "shutdown", "conditions", "scheduledtasks", "sbom"})
    void endpointSensivelNaoEhExposto(String endpoint) {
        assertThat(get("/actuator/" + endpoint).status()).isEqualTo(404);
    }

    /** Exportar exige endpoint no ambiente; sem ele, spans e métricas ficam só no processo. */
    @Test
    void semEndpointOtlpNenhumExportadorEhCriado() {
        assertThat(context.getBeansOfType(SpanExporter.class).values())
                .noneMatch(exportador -> exportador.getClass().getName().contains("Otlp"));
        assertThat(context.getBeansOfType(MeterRegistry.class).values())
                .noneMatch(registro -> registro.getClass().getName().contains("Otlp"));
    }
}
