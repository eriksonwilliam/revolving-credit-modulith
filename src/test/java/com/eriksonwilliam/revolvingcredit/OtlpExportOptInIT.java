package com.eriksonwilliam.revolvingcredit;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.sdk.trace.export.SpanExporter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Controle positivo de {@code ActuatorExposureIT}: com endpoint OTLP no ambiente o
 * exportador de traces existe. Amostragem zero, para nenhum span sair para o
 * endereço inexistente.
 */
@SpringBootTest(properties = {
    "management.opentelemetry.tracing.export.otlp.endpoint=http://127.0.0.1:1/v1/traces",
    "management.tracing.sampling.probability=0"})
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class OtlpExportOptInIT {

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) {
        TestJwtSupport.register(registry);
    }

    @Autowired
    private ApplicationContext context;

    @Test
    void comEndpointConfiguradoOExportadorOtlpDeTracesEhCriado() {
        assertThat(context.getBeansOfType(SpanExporter.class).values())
                .anyMatch(exportador -> exportador.getClass().getSimpleName().equals("OtlpHttpSpanExporter"));
    }
}
