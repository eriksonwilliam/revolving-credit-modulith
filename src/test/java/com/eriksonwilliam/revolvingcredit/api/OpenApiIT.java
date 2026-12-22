package com.eriksonwilliam.revolvingcredit.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;

/** O contrato OpenAPI descreve a API publicada e o Swagger UI responde em /docs. */
class OpenApiIT extends ApiIntegrationTest {

    @Test
    void contratoDescreveAsRotasDaJornada() {
        var contrato = get("/v3/api-docs");

        assertThat(contrato.status()).isEqualTo(200);
        var caminhos = contrato.json().get("paths");
        assertThat(caminhos.propertyNames()).contains("/customers", "/customers/{customerId}/credit-limit",
                "/purchases", "/invoices", "/payments", "/accounts/{customerId}", "/payable-invoices/{invoiceId}");
        assertThat(contrato.json().get("info").get("title").asString()).isEqualTo("Revolving Credit Modulith");
        var esquemas = contrato.json().get("components").get("securitySchemes");
        assertThat(esquemas.get("bearer-jwt").get("type").asString()).isEqualTo("http");
        assertThat(esquemas.get("bearer-jwt").get("scheme").asString()).isEqualTo("bearer");
        assertThat(esquemas.get("bearer-jwt").get("bearerFormat").asString()).isEqualTo("JWT");
        assertThat(contrato.json().get("security").get(0).get("bearer-jwt")).isNotNull();
    }

    @Test
    void pagamentoDeclaraAChaveDeIdempotenciaObrigatoria() {
        var parametros = get("/v3/api-docs").json().get("paths").get("/payments").get("post").get("parameters");

        assertThat(StreamSupport.stream(parametros.spliterator(), false)
                .filter(parametro -> parametro.get("name").asString().equals("Idempotency-Key"))
                .filter(parametro -> parametro.get("in").asString().equals("header"))
                .filter(parametro -> parametro.get("required").asBoolean()))
                .hasSize(1);
    }

    @Test
    void compraDeclaraAChaveDeIdempotenciaObrigatoria() {
        var parametros = get("/v3/api-docs").json().get("paths").get("/purchases").get("post").get("parameters");

        assertThat(StreamSupport.stream(parametros.spliterator(), false)
                .filter(parametro -> parametro.get("name").asString().equals("Idempotency-Key"))
                .filter(parametro -> parametro.get("in").asString().equals("header"))
                .filter(parametro -> parametro.get("required").asBoolean()))
                .hasSize(1);
    }

    @Test
    void swaggerUiRespondeEmDocs() {
        var pagina = get("/docs");

        assertThat(pagina.status()).isEqualTo(200);
        assertThat(pagina.contentType()).startsWith("text/html");
        assertThat(pagina.corpo()).contains("swagger-ui");
    }
}
