package com.eriksonwilliam.revolvingcredit.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.eriksonwilliam.revolvingcredit.TestcontainersConfiguration;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.OutputCaptureExtension;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Base dos testes de API: aplicação inteira num servidor HTTP real, numa porta
 * aleatória, com PostgreSQL real. As chamadas usam só o cliente HTTP do JDK; a
 * jornada é montada pela própria API, sem inserir dados à mão.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, ApiIntegrationTest.FailingEndpoint.class})
@ExtendWith(OutputCaptureExtension.class)
@ActiveProfiles("test")
abstract class ApiIntegrationTest {

    protected static final Duration ESPERA = Duration.ofSeconds(10);

    /** Rota só de teste que falha com erro inesperado, para provar o 500 sem vazamento. */
    @TestConfiguration(proxyBeanMethods = false)
    static class FailingEndpoint {

        @Bean
        FailingController failingController() {
            return new FailingController();
        }

        /** Recebe os spans no lugar de um coletor; o Boot o junta aos exportadores. */
        @Bean
        InMemorySpanExporter inMemorySpanExporter() {
            return InMemorySpanExporter.create();
        }
    }

    /** {@code @TestComponent}: fora do scan de componentes; só existe neste contexto, pelo bean acima. */
    @TestComponent
    @RestController
    static class FailingController {

        @GetMapping("/test-only/unexpected")
        String fail() {
            throw new IllegalStateException("detalhe interno: select * from account; com.example.Segredo");
        }
    }

    protected record Resposta(int status, String contentType, String corpo, JsonNode json) {
    }

    private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build();

    @LocalServerPort
    private int port;

    @Autowired
    protected JsonMapper json;

    @Autowired
    protected JdbcClient jdbc;

    @Autowired
    private InMemorySpanExporter spanExporter;

    @Autowired
    private SdkTracerProvider tracerProvider;

    /** Esvazia o exportador: cada teste lê só os spans que produziu. */
    protected void limparSpans() {
        tracerProvider.forceFlush().join(10, TimeUnit.SECONDS);
        spanExporter.reset();
    }

    /** Spans terminados até agora; os listeners assíncronos podem ainda estar rodando. */
    protected List<SpanData> spans() {
        tracerProvider.forceFlush().join(10, TimeUnit.SECONDS);
        return spanExporter.getFinishedSpanItems();
    }

    protected Resposta get(String caminho) {
        return enviar(HttpRequest.newBuilder(uri(caminho)).GET());
    }

    protected Resposta post(String caminho, Object corpo) {
        return postCru(caminho, json.writeValueAsString(corpo), Map.of());
    }

    protected Resposta post(String caminho, Object corpo, Map<String, String> cabecalhos) {
        return postCru(caminho, json.writeValueAsString(corpo), cabecalhos);
    }

    protected Resposta postCru(String caminho, String corpo, Map<String, String> cabecalhos) {
        var request = HttpRequest.newBuilder(uri(caminho))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(corpo));
        cabecalhos.forEach(request::header);
        return enviar(request);
    }

    private URI uri(String caminho) {
        return URI.create("http://localhost:" + port + caminho);
    }

    private Resposta enviar(HttpRequest.Builder request) {
        try {
            var response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            var contentType = response.headers().firstValue("Content-Type").orElse("");
            var corpo = response.body();
            var arvore = contentType.contains("json") && !corpo.isEmpty() ? json.readTree(corpo) : null;
            return new Resposta(response.statusCode(), contentType, corpo, arvore);
        } catch (IOException e) {
            throw new IllegalStateException("falha de E/S no teste HTTP", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("teste HTTP interrompido", e);
        }
    }

    /** Repete a chamada até o status esperado: a linha de crédito e a conta abrem por evento. */
    protected Resposta aguardar(int esperado, java.util.function.Supplier<Resposta> chamada) {
        var ultima = new Resposta[1];
        await().atMost(ESPERA).until(() -> (ultima[0] = chamada.get()).status() == esperado);
        return ultima[0];
    }

    protected static Map<String, Object> dinheiro(String valor) {
        return Map.of("amount", new java.math.BigDecimal(valor), "currency", "BRL");
    }

    protected UUID cadastrar() {
        var sufixo = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        var resposta = post("/customers", Map.of("name", "Cliente Api", "email",
                "a" + sufixo.toLowerCase() + "@example.com", "documentCountry", "BR", "documentNumber", sufixo));
        assertThat(resposta.status()).isEqualTo(201);
        return UUID.fromString(resposta.json().get("customerId").asString());
    }

    protected Resposta aprovar(UUID cliente, String limite) {
        return post("/customers/" + cliente + "/credit-limit", dinheiro(limite));
    }

    /** Cliente cadastrado, com limite aprovado e conta aberta, tudo pela API. */
    protected UUID clienteComConta(String limite) {
        var cliente = cadastrar();
        aguardar(200, () -> aprovar(cliente, limite));
        aguardar(200, () -> get("/accounts/" + cliente));
        return cliente;
    }

    protected Resposta comprar(UUID cliente, String valor, String moeda) {
        return post("/purchases", Map.of("customerId", cliente, "amount", new java.math.BigDecimal(valor),
                "currency", moeda));
    }

    /** Corte já passado, na precisão do banco, com a garantia de que o relógio andou depois dele. */
    protected static Instant corteAgora() {
        var corte = Instant.now().truncatedTo(ChronoUnit.MICROS);
        while (!Instant.now().truncatedTo(ChronoUnit.MICROS).isAfter(corte)) {
            Thread.onSpinWait();
        }
        return corte;
    }

    protected Resposta fechar(UUID cliente, Instant corte) {
        return post("/invoices", Map.of("customerId", cliente, "cycleEnd", corte.toString()));
    }

    /** Fecha o ciclo agora e espera a fatura a pagar chegar ao payment pelo evento. */
    protected UUID faturaAPagar(UUID cliente) {
        var fechamento = fechar(cliente, corteAgora());
        assertThat(fechamento.status()).isEqualTo(200);
        var fatura = UUID.fromString(fechamento.json().get("invoiceId").asString());
        aguardar(200, () -> get("/payable-invoices/" + fatura));
        return fatura;
    }

    protected Resposta pagar(UUID chave, UUID fatura, String valor, String moeda) {
        return post("/payments", Map.of("invoiceId", fatura, "amount", new java.math.BigDecimal(valor),
                "currency", moeda), Map.of("Idempotency-Key", chave.toString()));
    }

    protected static java.math.BigDecimal decimal(Resposta resposta, String campo) {
        return resposta.json().get(campo).decimalValue();
    }
}
