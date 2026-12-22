package com.eriksonwilliam.revolvingcredit.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.eriksonwilliam.revolvingcredit.TestJwtSupport;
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
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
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
    protected static final String SUJEITO_PADRAO = "sujeito-api";

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) {
        TestJwtSupport.register(registry);
    }

    /** Rota só de teste que falha com erro inesperado, para provar o 500 sem vazamento. */
    @TestConfiguration(proxyBeanMethods = false)
    static class FailingEndpoint {

        @Bean
        FailingController failingController() {
            return new FailingController();
        }

        @Bean
        ForbiddenController forbiddenController() {
            return new ForbiddenController();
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

    /** Rota só de teste que exige uma autoridade que o token comum não tem. */
    @TestComponent
    @RestController
    static class ForbiddenController {

        @GetMapping("/test-only/forbidden")
        @PreAuthorize("hasAuthority('SCOPE_admin')")
        String forbidden() {
            return "nunca deveria ser alcançado";
        }
    }

    protected record Resposta(int status, String contentType, String corpo, JsonNode json,
            Map<String, List<String>> headers) {

        protected String header(String nome) {
            var valores = headers.get(nome.toLowerCase(java.util.Locale.ROOT));
            return valores == null || valores.isEmpty() ? null : valores.getFirst();
        }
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
        return getComo(SUJEITO_PADRAO, caminho);
    }

    protected Resposta getComo(String sujeito, String caminho) {
        return enviar(HttpRequest.newBuilder(uri(caminho))
                .header("Authorization", "Bearer " + TestJwtSupport.token(sujeito))
                .GET());
    }

    protected Resposta getSemToken(String caminho) {
        return enviar(HttpRequest.newBuilder(uri(caminho)).GET());
    }

    protected Resposta getComTokenCru(String token, String caminho) {
        return enviar(HttpRequest.newBuilder(uri(caminho))
                .header("Authorization", "Bearer " + token)
                .GET());
    }

    protected Resposta post(String caminho, Object corpo) {
        return postComo(SUJEITO_PADRAO, caminho, corpo, Map.of());
    }

    protected Resposta post(String caminho, Object corpo, Map<String, String> cabecalhos) {
        return postComo(SUJEITO_PADRAO, caminho, corpo, cabecalhos);
    }

    protected Resposta postComo(String sujeito, String caminho, Object corpo) {
        return postComo(sujeito, caminho, corpo, Map.of());
    }

    protected Resposta postComo(String sujeito, String caminho, Object corpo, Map<String, String> cabecalhos) {
        return postCruComToken(caminho, json.writeValueAsString(corpo), cabecalhos, TestJwtSupport.token(sujeito));
    }

    protected Resposta postSemToken(String caminho, Object corpo) {
        return postSemToken(caminho, corpo, Map.of());
    }

    protected Resposta postSemToken(String caminho, Object corpo, Map<String, String> cabecalhos) {
        return enviarComCorpo(HttpRequest.newBuilder(uri(caminho)), json.writeValueAsString(corpo), cabecalhos);
    }

    protected Resposta postComTokenCru(String token, String caminho, Object corpo) {
        return postCruComToken(caminho, json.writeValueAsString(corpo), Map.of(), token);
    }

    protected Resposta postCru(String caminho, String corpo, Map<String, String> cabecalhos) {
        return postCruComToken(caminho, corpo, cabecalhos, TestJwtSupport.token(SUJEITO_PADRAO));
    }

    private Resposta postCruComToken(String caminho, String corpo, Map<String, String> cabecalhos, String token) {
        return enviarComCorpo(HttpRequest.newBuilder(uri(caminho)).header("Authorization", "Bearer " + token),
                corpo, cabecalhos);
    }

    private Resposta enviarComCorpo(HttpRequest.Builder request, String corpo, Map<String, String> cabecalhos) {
        request.header("Content-Type", "application/json")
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
            return new Resposta(response.statusCode(), contentType, corpo, arvore, response.headers().map());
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
        return cadastrarComo(SUJEITO_PADRAO);
    }

    protected UUID cadastrarComo(String sujeito) {
        var sufixo = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        var resposta = postComo(sujeito, "/customers", Map.of("name", "Cliente Api", "email",
                "a" + sufixo.toLowerCase() + "@example.com", "documentCountry", "BR", "documentNumber", sufixo));
        assertThat(resposta.status()).isEqualTo(201);
        return UUID.fromString(resposta.json().get("customerId").asString());
    }

    protected Resposta aprovar(UUID cliente, String limite) {
        return post("/customers/" + cliente + "/credit-limit", dinheiro(limite));
    }

    protected Resposta aprovarComo(String sujeito, UUID cliente, String limite) {
        return postComo(sujeito, "/customers/" + cliente + "/credit-limit", dinheiro(limite));
    }

    /** Cliente cadastrado, com limite aprovado e conta aberta, tudo pela API. */
    protected UUID clienteComConta(String limite) {
        return clienteComContaComo(SUJEITO_PADRAO, limite);
    }

    protected UUID clienteComContaComo(String sujeito, String limite) {
        var cliente = cadastrarComo(sujeito);
        aguardar(200, () -> aprovarComo(sujeito, cliente, limite));
        aguardar(200, () -> getComo(sujeito, "/accounts/" + cliente));
        return cliente;
    }

    protected Resposta comprar(UUID cliente, String valor, String moeda) {
        return comprarComo(SUJEITO_PADRAO, cliente, valor, moeda);
    }

    protected Resposta comprarComo(String sujeito, UUID cliente, String valor, String moeda) {
        return comprarComChave(sujeito, UUID.randomUUID(), cliente, valor, moeda);
    }

    protected Resposta comprarComChave(String sujeito, UUID chave, UUID cliente, String valor, String moeda) {
        return postComo(sujeito, "/purchases", Map.of("customerId", cliente, "amount",
                new java.math.BigDecimal(valor), "currency", moeda), Map.of("Idempotency-Key", chave.toString()));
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
        return fecharComo(SUJEITO_PADRAO, cliente, corte);
    }

    protected Resposta fecharComo(String sujeito, UUID cliente, Instant corte) {
        return postComo(sujeito, "/invoices", Map.of("customerId", cliente, "cycleEnd", corte.toString()));
    }

    /** Fecha o ciclo agora e espera a fatura a pagar chegar ao payment pelo evento. */
    protected UUID faturaAPagar(UUID cliente) {
        return faturaAPagarComo(SUJEITO_PADRAO, cliente);
    }

    protected UUID faturaAPagarComo(String sujeito, UUID cliente) {
        var fechamento = postComo(sujeito, "/invoices", Map.of("customerId", cliente,
                "cycleEnd", corteAgora().toString()));
        assertThat(fechamento.status()).isEqualTo(200);
        var fatura = UUID.fromString(fechamento.json().get("invoiceId").asString());
        aguardar(200, () -> getComo(sujeito, "/payable-invoices/" + fatura));
        return fatura;
    }

    protected Resposta pagar(UUID chave, UUID fatura, String valor, String moeda) {
        return pagarComo(SUJEITO_PADRAO, chave, fatura, valor, moeda);
    }

    protected Resposta pagarComo(String sujeito, UUID chave, UUID fatura, String valor, String moeda) {
        return postComo(sujeito, "/payments", Map.of("invoiceId", fatura, "amount",
                new java.math.BigDecimal(valor), "currency", moeda), Map.of("Idempotency-Key", chave.toString()));
    }

    protected static java.math.BigDecimal decimal(Resposta resposta, String campo) {
        return resposta.json().get(campo).decimalValue();
    }
}
