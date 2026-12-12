package com.eriksonwilliam.revolvingcredit.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.micrometer.core.instrument.MeterRegistry;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;

/**
 * Prova por varredura: uma jornada com dados pessoais e valores distintivos,
 * recusas e um erro inesperado não deixa nenhum desses dados em atributo de span,
 * tag de métrica ou log.
 */
class ObservabilityPrivacyIT extends ApiIntegrationTest {

    private static final String NOME = "Quirina Zaplatova";
    /** Únicos por execução, porque o cadastro recusa e-mail e documento repetidos. */
    private final String marca = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
    private final String email = "quirina.zq7" + marca.toLowerCase() + "@example.com";
    private final String documento = "DOCZQ7" + marca;
    private static final String EMAIL_INVALIDO = "semarroba.zq7x";
    private static final String LIMITE = "8241.37";
    private static final String COMPRA = "437.29";
    private static final String COMPRA_ACIMA = "9999.97";
    private static final String PARCIAL = "137.19";
    private static final String PAGAMENTO_ACIMA = "777.77";
    private static final String RESTANTE = "300.10";

    /** Dado pessoal, valor (com e sem ponto) e o conteúdo da exceção inesperada. */
    private final String[] proibidos = List.of("Quirina", "Zaplatova", email, "quirina.zq7", documento,
            "DOCZQ7", EMAIL_INVALIDO, LIMITE, "824137", COMPRA, "43729", COMPRA_ACIMA, "999997", PARCIAL, "13719",
            PAGAMENTO_ACIMA, "77777", RESTANTE, "30010", "Segredo", "select *").toArray(String[]::new);

    private static final Pattern UUID_PATTERN =
            Pattern.compile(".*[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}.*");

    private static final Set<String> TAGS_DE_NEGOCIO = Set.of("outcome", "reason", "status", "event_type",
            "module.identifier", "error");

    @Autowired
    private MeterRegistry meters;

    private Map<String, Object> cadastro(String email) {
        return Map.of("name", NOME, "email", email, "documentCountry", "BR", "documentNumber", documento);
    }

    private long incompletas() {
        return jdbc.sql("select count(*) from event_publication where completion_date is null")
                .query(Long.class).single();
    }

    /** Recusas primeiro e o erro inesperado por último, para separar o log de cada um. */
    private void jornadaComRecusasEErro() {
        var cadastro = post("/customers", cadastro(email));
        assertThat(cadastro.status()).isEqualTo(201);
        var cliente = UUID.fromString(cadastro.json().get("customerId").asString());
        assertThat(post("/customers", cadastro(email)).status()).isEqualTo(409);
        assertThat(post("/customers", cadastro(EMAIL_INVALIDO)).status()).isEqualTo(400);

        aguardar(200, () -> aprovar(cliente, LIMITE));
        aguardar(200, () -> get("/accounts/" + cliente));
        assertThat(comprar(cliente, COMPRA, "BRL").status()).isEqualTo(201);
        assertThat(comprar(cliente, COMPRA_ACIMA, "BRL").status()).isEqualTo(422);
        assertThat(comprar(cliente, "10.001", "BRL").status()).isEqualTo(400);

        var fatura = faturaAPagar(cliente);
        var chave = UUID.randomUUID();
        assertThat(pagar(chave, fatura, PARCIAL, "BRL").status()).isEqualTo(201);
        assertThat(pagar(chave, fatura, PARCIAL, "BRL").status()).isEqualTo(200);
        assertThat(pagar(chave, fatura, RESTANTE, "BRL").status()).isEqualTo(409);
        assertThat(pagar(UUID.randomUUID(), fatura, PAGAMENTO_ACIMA, "BRL").status()).isEqualTo(422);
        assertThat(pagar(UUID.randomUUID(), fatura, RESTANTE, "BRL").status()).isEqualTo(201);
        await().atMost(ESPERA).until(() -> incompletas() == 0);

        assertThat(get("/test-only/unexpected").status()).isEqualTo(500);
    }

    private static List<String> textos(SpanData span) {
        var textos = new ArrayList<String>();
        textos.add(span.getName());
        textos.add(span.getStatus().getDescription());
        span.getAttributes().forEach((chave, valor) -> textos.add(chave.getKey() + "=" + valor));
        span.getEvents().forEach(evento -> {
            textos.add(evento.getName());
            evento.getAttributes().forEach((chave, valor) -> textos.add(chave.getKey() + "=" + valor));
        });
        return textos;
    }

    @Test
    void spansMetricasELogsNaoCarregamDadoPessoalNemValor(CapturedOutput saida) {
        limparSpans();

        jornadaComRecusasEErro();

        var spans = spans();
        assertThat(spans).hasSizeGreaterThan(20);
        assertThat(spans.stream().flatMap(span -> textos(span).stream()))
                .allSatisfy(texto -> assertThat(texto).doesNotContain(proibidos));

        assertThat(meters.getMeters()).isNotEmpty().allSatisfy(medidor -> medidor.getId().getTags()
                .forEach(tag -> assertThat(tag.getValue()).as(medidor.getId().getName() + " " + tag.getKey())
                        .doesNotContain(proibidos).doesNotMatch(UUID_PATTERN).doesNotContain("@")));
        assertThat(meters.getMeters().stream().filter(medidor -> medidor.getId().getName().startsWith("credit.")))
                .isNotEmpty()
                .allSatisfy(medidor -> assertThat(medidor.getId().getTags())
                        .allSatisfy(tag -> assertThat(TAGS_DE_NEGOCIO).contains(tag.getKey())));

        assertThat(saida.getAll()).doesNotContain(proibidos);
    }

    @Test
    void recusaEsperadaVaiParaInfoSemPilhaESo500VaiParaError(CapturedOutput saida) {
        // Só o trecho desta jornada: a subida do contexto e os testes anteriores também escrevem no log.
        var inicioDaJornada = saida.getAll().length();

        jornadaComRecusasEErro();

        var log = saida.getAll().substring(inicioDaJornada);
        var mensagemDo500 = log.indexOf("Erro inesperado ao atender requisição HTTP");
        assertThat(mensagemDo500).isPositive();
        var inicioDo500 = log.lastIndexOf('\n', mensagemDo500) + 1;
        var antes = log.substring(0, inicioDo500);

        assertThat(antes).contains("Operação 'purchase authorize' recusada: outcome=refused, "
                        + "reason=insufficient_available_limit")
                .contains("Operação 'payment apply' recusada: outcome=refused, reason=key_conflict")
                .contains("Operação 'customer register' recusada: outcome=refused, reason=duplicate")
                .contains("Operação 'purchase authorize' recusada: outcome=invalid_input, reason=none");
        assertThat(antes.lines().filter(linha -> linha.contains("recusada")))
                .allSatisfy(linha -> assertThat(linha).contains(" INFO "));
        assertThat(antes).doesNotContain(" ERROR ", " WARN ", "\tat ", "Exception");
        assertThat(log.lines().filter(linha -> linha.contains(" ERROR "))).singleElement()
                .satisfies(linha -> assertThat(linha).contains("Erro inesperado ao atender requisição HTTP"));
        assertThat(log.substring(inicioDo500)).contains("RedactedException: java.lang.IllegalStateException")
                .contains("\tat ").doesNotContain("Segredo", "select *");
    }

    @Test
    void valoresDistintivosNaoAparecemComoNumeroNosAtributos() {
        limparSpans();

        jornadaComRecusasEErro();

        var numeros = Set.of(new BigDecimal(LIMITE), new BigDecimal(COMPRA), new BigDecimal(PARCIAL),
                new BigDecimal(RESTANTE), new BigDecimal(COMPRA_ACIMA), new BigDecimal(PAGAMENTO_ACIMA));
        assertThat(spans()).allSatisfy(span -> span.getAttributes().forEach((chave, valor) -> {
            if (valor instanceof Number numero) {
                assertThat(numeros).doesNotContain(new BigDecimal(numero.toString()));
            }
        }));
    }
}
