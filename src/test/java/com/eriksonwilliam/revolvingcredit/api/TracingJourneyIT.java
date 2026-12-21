package com.eriksonwilliam.revolvingcredit.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** A jornada inteira gera um trace por requisição, com o span de negócio e os módulos envolvidos. */
class TracingJourneyIT extends ApiIntegrationTest {

    private static final Pattern UUID_PATTERN =
            Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    private static String atributo(SpanData span, String chave) {
        return span.getAttributes().get(AttributeKey.stringKey(chave));
    }

    private SpanData negocio(List<SpanData> spans, String nome, String outcome) {
        return spans.stream()
                .filter(span -> span.getName().equals(nome) && outcome.equals(atributo(span, "outcome")))
                .findFirst().orElseThrow(() -> new AssertionError("span ausente: " + nome + " " + outcome));
    }

    private static List<SpanData> doTrace(List<SpanData> spans, SpanData referencia) {
        return spans.stream().filter(span -> span.getTraceId().equals(referencia.getTraceId())).toList();
    }

    private static SpanData pai(List<SpanData> spans, SpanData filho) {
        return spans.stream().filter(span -> span.getSpanId().equals(filho.getParentSpanId()))
                .findFirst().orElseThrow(() -> new AssertionError("pai ausente: " + filho.getName()));
    }

    /**
     * O span HTTP pode ter filtros internos no caminho até o span de negócio
     * (a cadeia de segurança, por exemplo); sobe até o primeiro SERVER.
     */
    private static SpanData spanHttp(List<SpanData> spans, SpanData operacao) {
        var atual = operacao;
        while (true) {
            var pai = pai(spans, atual);
            if (pai.getKind() == SpanKind.SERVER) {
                return pai;
            }
            atual = pai;
        }
    }

    private long incompletas() {
        return jdbc.sql("select count(*) from event_publication where completion_date is null")
                .query(Long.class).single();
    }

    @Test
    void cadaOperacaoDaJornadaTemSpanDeNegocioDentroDoSpanHttp() {
        limparSpans();
        var cliente = clienteComConta("1000.00");
        aguardar(201, () -> comprar(cliente, "400.00", "BRL"));
        var fatura = faturaAPagar(cliente);
        assertThat(pagar(UUID.randomUUID(), fatura, "100.00", "BRL").status()).isEqualTo(201);
        await().atMost(ESPERA).until(() -> incompletas() == 0);

        var spans = spans();
        var operacoes = List.of(
                negocio(spans, "customer register", "registered"),
                negocio(spans, "credit limit approve", "approved"),
                negocio(spans, "purchase authorize", "authorized"),
                negocio(spans, "invoice close", "closed"),
                negocio(spans, "payment apply", "applied"));

        assertThat(operacoes).allSatisfy(operacao -> {
            assertThat(operacao.getStatus().getStatusCode()).isEqualTo(StatusCode.UNSET);
            assertThat(atributo(operacao, "reason")).isEqualTo("none");
            var http = spanHttp(spans, operacao);
            assertThat(http.getKind()).isEqualTo(SpanKind.SERVER);
            assertThat(http.getName()).startsWith("http post ");
        });
    }

    @Test
    void traceAtravessaOsModulosEOsListenersAssincronos() {
        limparSpans();
        var cliente = clienteComConta("1000.00");
        aguardar(201, () -> comprar(cliente, "400.00", "BRL"));
        var fatura = faturaAPagar(cliente);
        pagar(UUID.randomUUID(), fatura, "100.00", "BRL");
        // O span do listener fecha depois que a publicação é marcada como concluída: o
        // interceptor de observação envolve a transação. Por isso espera os spans, não o registro.
        await().atMost(ESPERA).untilAsserted(() -> {
            var spans = spans();
            var aprovacao = doTrace(spans, negocio(spans, "credit limit approve", "approved"));
            assertThat(aprovacao).extracting(SpanData::getName)
                    .anyMatch(nome -> nome.contains("CreditLimitApprovedListener.on"))
                    .anyMatch(nome -> nome.contains("NotificationListener.on"));
            assertThat(doTrace(spans, negocio(spans, "purchase authorize", "authorized")))
                    .extracting(SpanData::getName).anyMatch(nome -> nome.contains("ReserveLimit.reserve"));
            assertThat(doTrace(spans, negocio(spans, "invoice close", "closed")))
                    .extracting(SpanData::getName)
                    .anyMatch(nome -> nome.contains("BillCycle.bill"))
                    .anyMatch(nome -> nome.contains("InvoiceClosedListener.on"));
            assertThat(doTrace(spans, negocio(spans, "payment apply", "applied")))
                    .extracting(SpanData::getName).anyMatch(nome -> nome.contains("ApplyPayment.applyPayment"));
        });
    }

    @Test
    void recusaDeNegocioNaoMarcaOSpanComoErro() {
        var cliente = clienteComConta("100.00");
        limparSpans();

        assertThat(comprar(cliente, "100.01", "BRL").status()).isEqualTo(422);

        var recusa = negocio(spans(), "purchase authorize", "refused");
        assertThat(atributo(recusa, "reason")).isEqualTo("insufficient_available_limit");
        assertThat(recusa.getStatus().getStatusCode()).isEqualTo(StatusCode.UNSET);
        assertThat(recusa.getEvents()).isEmpty();
    }

    @Test
    void atributosDeIdDoSpanDeNegocioSaoSoUuids() {
        limparSpans();
        var cliente = clienteComConta("1000.00");
        aguardar(201, () -> comprar(cliente, "400.00", "BRL"));
        var fatura = faturaAPagar(cliente);
        pagar(UUID.randomUUID(), fatura, "100.00", "BRL");

        var negocio = spans().stream().filter(span -> atributo(span, "outcome") != null
                && !span.getKind().equals(SpanKind.SERVER)).toList();

        assertThat(negocio).isNotEmpty().allSatisfy(span -> span.getAttributes().forEach((chave, valor) -> {
            switch (chave.getKey()) {
                case "outcome", "reason", "module.identifier" -> assertThat(valor.toString()).matches("[a-z_]+");
                default -> assertThat(valor.toString()).as(chave.getKey()).matches(UUID_PATTERN);
            }
        }));
    }
}
