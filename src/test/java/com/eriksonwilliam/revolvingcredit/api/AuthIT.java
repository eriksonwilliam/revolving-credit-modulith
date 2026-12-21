package com.eriksonwilliam.revolvingcredit.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.eriksonwilliam.revolvingcredit.TestJwtSupport;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Entrada da API: só health é público, todo o resto exige um JWT válido e uma
 * identidade com permissão. As respostas de 401/403 são fixas e não repetem
 * token, claims, subject, caminho nem detalhes internos.
 */
class AuthIT extends ApiIntegrationTest {

    private static final String[] PROIBIDOS_NO_CORPO = {
        "Exception", "exception", "com.eriksonwilliam", "java.", "org.springframework",
        "tools.jackson", "select ", "insert ", "trace", "\tat ", "Authorization", "Bearer",
        "sujeito-api", "dono-api", "http://issuer.test", "http://outro-emissor.test", "SCOPE_admin"
    };

    private static void assertProblema(Resposta resposta, int status, String title, String detail) {
        assertThat(resposta.status()).as(resposta.corpo()).isEqualTo(status);
        assertThat(resposta.contentType()).startsWith("application/problem+json");
        assertThat(resposta.json().get("status").asInt()).isEqualTo(status);
        assertThat(resposta.json().get("title").asString()).isEqualTo(title);
        assertThat(resposta.json().get("detail").asString()).isEqualTo(detail);
        assertThat(resposta.json().has("reason")).isFalse();
        assertThat(resposta.corpo()).doesNotContain(PROIBIDOS_NO_CORPO);
    }

    private static void assert401(Resposta resposta) {
        assertProblema(resposta, 401, "Não autenticado", "Autenticação necessária ou token inválido");
        assertThat(resposta.header("WWW-Authenticate")).isEqualTo("Bearer");
        assertThat(resposta.json().has("path")).isFalse();
    }

    private static void assert403(Resposta resposta) {
        assertProblema(resposta, 403, "Acesso negado", "Acesso negado");
        assertThat(resposta.header("WWW-Authenticate")).isNull();
        assertThat(resposta.json().has("path")).isFalse();
    }

    private long clientesComEmail(String email) {
        return jdbc.sql("select count(*) from customer where email = :email")
                .param("email", email).query(Long.class).single();
    }

    @Test
    void healthEhPublicoENaoDependeDeToken() {
        for (var caminho : List.of("/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness")) {
            var resposta = getSemToken(caminho);
            assertThat(resposta.status()).as(caminho).isEqualTo(200);
            assertThat(resposta.json().get("status").asString()).isEqualTo("UP");
        }
    }

    @Test
    void actuatorRestanteOpenApiEDocsExigemToken() {
        for (var caminho : List.of("/actuator", "/actuator/metrics", "/v3/api-docs", "/docs")) {
            assert401(getSemToken(caminho));
        }
    }

    @Test
    void semTokenTodasAsRotasDaJornadaRespondem401SemEfeito() {
        var cliente = cadastrar();
        var email = "sem-token-" + UUID.randomUUID() + "@example.com";
        var clienteSemToken = Map.of("name", "Sem Token", "email", email, "documentCountry", "BR",
                "documentNumber", "ST" + UUID.randomUUID().toString().substring(0, 10).toUpperCase());
        var fatura = UUID.randomUUID();
        var pagamento = Map.of("invoiceId", fatura, "amount", new BigDecimal("10.00"), "currency", "BRL");

        var respostas = List.of(
                postSemToken("/customers", clienteSemToken),
                postSemToken("/customers/" + cliente + "/credit-limit", dinheiro("100.00")),
                getSemToken("/accounts/" + cliente),
                postSemToken("/purchases", Map.of("customerId", cliente, "amount", new BigDecimal("10.00"),
                        "currency", "BRL")),
                postSemToken("/invoices", Map.of("customerId", cliente, "cycleEnd", corteAgora().toString())),
                getSemToken("/payable-invoices/" + fatura),
                postSemToken("/payments", pagamento, Map.of("Idempotency-Key", UUID.randomUUID().toString())));

        respostas.forEach(AuthIT::assert401);
        assertThat(clientesComEmail(email)).isZero();
        assertThat(jdbc.sql("select count(*) from purchase where customer_id = :cliente")
                .param("cliente", cliente).query(Long.class).single()).isZero();
        assertThat(jdbc.sql("select count(*) from invoice where customer_id = :cliente")
                .param("cliente", cliente).query(Long.class).single()).isZero();
        assertThat(jdbc.sql("select count(*) from invoice_payment where invoice_id = :fatura")
                .param("fatura", fatura).query(Long.class).single()).isZero();
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "malformado",
            "expirado",
            "emissor-errado",
            "assinatura-errada",
            "sem-subject",
            "subject-em-branco"})
    void tokenInvalidoResponde401SemRepetirTokenOuClaims(String caso) {
        var token = switch (caso) {
            case "malformado" -> TestJwtSupport.malformedToken();
            case "expirado" -> TestJwtSupport.expiredToken("sujeito-api");
            case "emissor-errado" -> TestJwtSupport.tokenWithWrongIssuer("sujeito-api");
            case "assinatura-errada" -> TestJwtSupport.tokenWithWrongSignature("sujeito-api");
            case "sem-subject" -> TestJwtSupport.tokenWithoutSubject();
            case "subject-em-branco" -> TestJwtSupport.tokenWithBlankSubject();
            default -> throw new IllegalArgumentException(caso);
        };

        var resposta = getComTokenCru(token, "/accounts/" + UUID.randomUUID());

        assert401(resposta);
        assertThat(resposta.corpo()).doesNotContain(token).doesNotContain("nao-e-um-jwt");
    }

    @Test
    void tokenValidoSemPermissaoRecebe403ProblemDetailSemDetalheInterno() {
        var resposta = get("/test-only/forbidden");

        assert403(resposta);
        assertThat(resposta.corpo()).doesNotContain("forbidden", "/test-only", "PreAuthorize",
                "AccessDenied", "autoridade");
    }
}
