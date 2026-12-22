package com.eriksonwilliam.revolvingcredit.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Cada erro da API sai como {@code application/problem+json}, com o status do
 * mapeamento, sem efeito e sem pilha, SQL ou nome de classe no corpo.
 */
class ApiErrorsIT extends ApiIntegrationTest {

    private static final String[] VAZAMENTOS = {"Exception", "exception", "com.eriksonwilliam", "java.",
        "org.springframework", "tools.jackson", "select ", "insert ", "trace", "\tat "};

    private Resposta problema(Resposta resposta, int status) {
        assertThat(resposta.status()).as(resposta.corpo()).isEqualTo(status);
        assertThat(resposta.contentType()).startsWith("application/problem+json");
        assertThat(resposta.json().get("status").asInt()).isEqualTo(status);
        assertThat(resposta.json().get("title").asString()).isNotBlank();
        assertThat(resposta.corpo()).doesNotContain(VAZAMENTOS);
        return resposta;
    }

    private String detalhe(Resposta resposta) {
        return resposta.json().get("detail").asString();
    }

    private long pagamentos(UUID fatura) {
        return jdbc.sql("select count(*) from invoice_payment where invoice_id = :fatura")
                .param("fatura", fatura).query(Long.class).single();
    }

    // ---------- 400

    @Test
    void valorComMaisDeDuasCasasEhRecusadoNaEntradaSemEfeito() {
        var cliente = clienteComConta("1000.00");
        aguardar(201, () -> comprar(cliente, "400.00", "BRL"));
        var fatura = faturaAPagar(cliente);

        assertThat(detalhe(problema(pagar(UUID.randomUUID(), fatura, "150.005", "BRL"), 400)))
                .contains("mais de 2 casas decimais");
        assertThat(detalhe(problema(pagar(UUID.randomUUID(), fatura, "1e17", "BRL"), 400)))
                .contains("fora do limite de entrada");
        assertThat(detalhe(problema(comprar(cliente, "10.001", "BRL"), 400))).contains("mais de 2 casas decimais");
        assertThat(detalhe(problema(aprovar(cadastrar(), "100.001"), 400))).contains("mais de 2 casas decimais");

        assertThat(pagamentos(fatura)).isZero();
        assertThat(decimal(get("/accounts/" + cliente), "outstandingBalance")).isEqualByComparingTo("400.00");
    }

    @Test
    void valorZeroEhRecusadoComErroDeEntrada() {
        var cliente = clienteComConta("1000.00");
        aguardar(201, () -> comprar(cliente, "400.00", "BRL"));
        var fatura = faturaAPagar(cliente);

        problema(pagar(UUID.randomUUID(), fatura, "0", "BRL"), 400);
        problema(comprar(cliente, "0", "BRL"), 400);
        assertThat(pagamentos(fatura)).isZero();
    }

    @Test
    void limiteNaoPositivoEhRecusado() {
        var cliente = cadastrar();

        aguardar(400, () -> aprovar(cliente, "0"));
    }

    @Test
    void cadastroInvalidoDizOCampoSemRepetirODado() {
        var resposta = problema(post("/customers", Map.of("name", "Cliente", "email", "sem-arroba",
                "documentCountry", "BR", "documentNumber", "ABC123")), 400);

        assertThat(detalhe(resposta)).contains("email").doesNotContain("sem-arroba");
    }

    @Test
    void corpoMalformadoOuIncompletoTemDetalheFixo() {
        var chave = Map.of("Idempotency-Key", UUID.randomUUID().toString());
        var malformado = problema(postCru("/purchases", "{\"customerId\":", chave), 400);
        var semCampo = problema(post("/purchases", Map.of("amount", new BigDecimal("10.00"), "currency", "BRL"),
                chave), 400);
        var idInvalido = problema(post("/purchases", Map.of("customerId", "nao-e-uuid",
                "amount", new BigDecimal("10.00"), "currency", "BRL"), chave), 400);

        assertThat(detalhe(malformado)).isEqualTo(detalhe(semCampo)).isEqualTo(detalhe(idInvalido))
                .isEqualTo("Corpo da requisição ausente, malformado ou com campo obrigatório faltando");
    }

    @Test
    void pagamentoExigeChaveDeIdempotenciaValida() {
        var corpo = Map.of("invoiceId", UUID.randomUUID(), "amount", new BigDecimal("10.00"), "currency", "BRL");

        problema(post("/payments", corpo), 400);
        problema(post("/payments", corpo, Map.of("Idempotency-Key", "nao-e-uuid")), 400);
    }

    @Test
    void compraExigeChaveDeIdempotenciaValida() {
        var corpo = Map.of("customerId", UUID.randomUUID(), "amount", new BigDecimal("10.00"), "currency", "BRL");

        problema(post("/purchases", corpo), 400);
        problema(post("/purchases", corpo, Map.of("Idempotency-Key", "nao-e-uuid")), 400);
    }

    @Test
    void caminhoComIdInvalidoEhRecusado() {
        problema(get("/accounts/nao-e-uuid"), 400);
    }

    // ---------- 404

    @Test
    void recursoInexistenteResponde404() {
        var desconhecido = UUID.randomUUID();

        problema(get("/accounts/" + desconhecido), 404);
        problema(get("/payable-invoices/" + desconhecido), 404);
        problema(pagar(UUID.randomUUID(), desconhecido, "10.00", "BRL"), 404);
        problema(aprovar(desconhecido, "100.00"), 404);
        assertThat(problema(comprar(desconhecido, "10.00", "BRL"), 404).json().get("reason").asString())
                .isEqualTo("ACCOUNT_NOT_FOUND");
        assertThat(problema(fechar(desconhecido, corteAgora()), 404).json().get("reason").asString())
                .isEqualTo("ACCOUNT_NOT_FOUND");
        problema(get("/rota-que-nao-existe"), 404);
    }

    // ---------- 409

    @Test
    void cadastroDuplicadoResponde409SemDizerQualDado() {
        var corpo = Map.of("name", "Cliente", "email", "dup" + UUID.randomUUID().toString().substring(0, 8)
                + "@example.com", "documentCountry", "BR", "documentNumber", "D" + System.nanoTime());
        assertThat(post("/customers", corpo).status()).isEqualTo(201);

        assertThat(detalhe(problema(post("/customers", corpo), 409))).contains("e-mail ou documento");
    }

    @Test
    void mesmaChaveComOutrosDadosResponde409SemEfeito() {
        var cliente = clienteComConta("1000.00");
        aguardar(201, () -> comprar(cliente, "400.00", "BRL"));
        var fatura = faturaAPagar(cliente);
        var chave = UUID.randomUUID();
        assertThat(pagar(chave, fatura, "100.00", "BRL").status()).isEqualTo(201);

        problema(pagar(chave, fatura, "120.00", "BRL"), 409);

        assertThat(pagamentos(fatura)).isEqualTo(1);
        assertThat(decimal(get("/accounts/" + cliente), "outstandingBalance")).isEqualByComparingTo("300.00");
    }

    @Test
    void aprovacaoRepetidaResponde409() {
        var cliente = clienteComConta("1000.00");

        problema(aprovar(cliente, "2000.00"), 409);
        assertThat(decimal(get("/accounts/" + cliente), "totalLimit")).isEqualByComparingTo("1000.00");
    }

    @Test
    void corteQueNaoEhPosteriorAoUltimoResponde409() {
        var cliente = clienteComConta("1000.00");
        var anterior = corteAgora();
        var ultimo = corteAgora();
        assertThat(fechar(cliente, ultimo).status()).isEqualTo(200);

        var recusa = problema(fechar(cliente, anterior), 409);

        assertThat(recusa.json().get("reason").asString()).isEqualTo("CYCLE_END_NOT_AFTER_LAST_CLOSED");
    }

    // ---------- 422

    @Test
    void compraAcimaDoLimiteOuEmOutraMoedaResponde422SemEfeito() {
        var cliente = clienteComConta("100.00");

        assertThat(problema(comprar(cliente, "100.01", "BRL"), 422).json().get("reason").asString())
                .isEqualTo("INSUFFICIENT_AVAILABLE_LIMIT");
        assertThat(problema(comprar(cliente, "10.00", "USD"), 422).json().get("reason").asString())
                .isEqualTo("CURRENCY_MISMATCH");
        assertThat(decimal(get("/accounts/" + cliente), "available")).isEqualByComparingTo("100.00");
    }

    @Test
    void pagamentoAcimaDoSaldoOuEmOutraMoedaResponde422SemEfeito() {
        var cliente = clienteComConta("1000.00");
        aguardar(201, () -> comprar(cliente, "400.00", "BRL"));
        var fatura = faturaAPagar(cliente);

        problema(pagar(UUID.randomUUID(), fatura, "400.01", "BRL"), 422);
        problema(pagar(UUID.randomUUID(), fatura, "10.00", "USD"), 422);

        assertThat(pagamentos(fatura)).isZero();
        assertThat(decimal(get("/accounts/" + cliente), "outstandingBalance")).isEqualByComparingTo("400.00");
    }

    @Test
    void corteNoFuturoResponde422() {
        var cliente = clienteComConta("1000.00");

        var recusa = problema(fechar(cliente, Instant.now().plus(Duration.ofDays(1))), 422);

        assertThat(recusa.json().get("reason").asString()).isEqualTo("CYCLE_END_IN_FUTURE");
    }

    // ---------- 500

    @Test
    void erroInesperadoResponde500ComTextoFixo() {
        var resposta = problema(get("/test-only/unexpected"), 500);

        assertThat(detalhe(resposta)).isEqualTo("Erro interno");
        assertThat(resposta.corpo()).doesNotContain("Segredo", "account", "detalhe interno");
    }
}
