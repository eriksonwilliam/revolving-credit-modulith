package com.eriksonwilliam.revolvingcredit.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Cada métrica de negócio conta o que a API fez, por {@code outcome} e
 * {@code reason}. O contexto é compartilhado com outros testes, então cada
 * verificação compara o antes e o depois.
 */
class BusinessMetricsIT extends ApiIntegrationTest {

    @Autowired
    private MeterRegistry meters;

    private long chamadas(String metrica, String outcome, String reason) {
        return meters.find(metrica).tag("outcome", outcome).tag("reason", reason).timers().stream()
                .mapToLong(Timer::count).sum();
    }

    private Map<String, Object> cadastroCom(String sufixo, String email) {
        return Map.of("name", "Cliente Metrica", "email", email, "documentCountry", "BR",
                "documentNumber", sufixo);
    }

    @Test
    void cadastrosContamRegistradoDuplicadoEEntradaInvalida() {
        var registrados = chamadas("credit.customer.registrations", "registered", "none");
        var duplicados = chamadas("credit.customer.registrations", "refused", "duplicate");
        var invalidos = chamadas("credit.customer.registrations", "invalid_input", "none");
        var sufixo = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        var email = "m" + sufixo.toLowerCase() + "@example.com";

        assertThat(post("/customers", cadastroCom(sufixo, email)).status()).isEqualTo(201);
        assertThat(post("/customers", cadastroCom(sufixo, email)).status()).isEqualTo(409);
        assertThat(post("/customers", cadastroCom(sufixo, "sem-arroba")).status()).isEqualTo(400);

        assertThat(chamadas("credit.customer.registrations", "registered", "none")).isEqualTo(registrados + 1);
        assertThat(chamadas("credit.customer.registrations", "refused", "duplicate")).isEqualTo(duplicados + 1);
        assertThat(chamadas("credit.customer.registrations", "invalid_input", "none")).isEqualTo(invalidos + 1);
    }

    @Test
    void aprovacoesContamAprovadaJaAprovadaEInexistente() {
        var cliente = cadastrar();
        var aprovadas = chamadas("credit.limit.approvals", "approved", "none");
        var jaAprovadas = chamadas("credit.limit.approvals", "refused", "already_approved");
        var inexistentes = chamadas("credit.limit.approvals", "refused", "credit_line_not_found");

        aguardar(200, () -> aprovar(cliente, "500.00"));
        assertThat(aprovar(cliente, "500.00").status()).isEqualTo(409);
        assertThat(aprovar(UUID.randomUUID(), "500.00").status()).isEqualTo(404);

        assertThat(chamadas("credit.limit.approvals", "approved", "none")).isEqualTo(aprovadas + 1);
        assertThat(chamadas("credit.limit.approvals", "refused", "already_approved")).isEqualTo(jaAprovadas + 1);
        // aguardar() pode ter repetido a aprovação enquanto a linha de crédito abria pelo evento.
        assertThat(chamadas("credit.limit.approvals", "refused", "credit_line_not_found"))
                .isGreaterThanOrEqualTo(inexistentes + 1);
    }

    @Test
    void comprasContamAutorizadaRecusadaPorMotivoEEntradaInvalida() {
        var cliente = clienteComConta("100.00");
        var autorizadas = chamadas("credit.purchases", "authorized", "none");
        var semLimite = chamadas("credit.purchases", "refused", "insufficient_available_limit");
        var invalidas = chamadas("credit.purchases", "invalid_input", "none");

        assertThat(comprar(cliente, "60.00", "BRL").status()).isEqualTo(201);
        assertThat(comprar(cliente, "60.00", "BRL").status()).isEqualTo(422);
        assertThat(comprar(cliente, "1.001", "BRL").status()).isEqualTo(400);

        assertThat(chamadas("credit.purchases", "authorized", "none")).isEqualTo(autorizadas + 1);
        assertThat(chamadas("credit.purchases", "refused", "insufficient_available_limit")).isEqualTo(semLimite + 1);
        assertThat(chamadas("credit.purchases", "invalid_input", "none")).isEqualTo(invalidas + 1);
    }

    @Test
    void fechamentosContamFaturaFechadaEDevolvidaPorIdempotencia() {
        var cliente = clienteComConta("100.00");
        assertThat(comprar(cliente, "10.00", "BRL").status()).isEqualTo(201);
        var fechadas = chamadas("credit.invoice.closings", "closed", "none");
        var jaFechadas = chamadas("credit.invoice.closings", "already_closed", "none");
        var corte = corteAgora();

        assertThat(fechar(cliente, corte).status()).isEqualTo(200);
        assertThat(fechar(cliente, corte).status()).isEqualTo(200);

        assertThat(chamadas("credit.invoice.closings", "closed", "none")).isEqualTo(fechadas + 1);
        assertThat(chamadas("credit.invoice.closings", "already_closed", "none")).isEqualTo(jaFechadas + 1);
    }

    @Test
    void pagamentosContamAplicadoDuplicadoEConflitoDeChave() {
        var cliente = clienteComConta("100.00");
        assertThat(comprar(cliente, "50.00", "BRL").status()).isEqualTo(201);
        var fatura = faturaAPagar(cliente);
        var aplicados = chamadas("credit.payments", "applied", "none");
        var duplicados = chamadas("credit.payments", "replayed", "none");
        var conflitos = chamadas("credit.payments", "refused", "key_conflict");
        var acima = chamadas("credit.payments", "refused", "exceeds_invoice_balance");
        var chave = UUID.randomUUID();

        assertThat(pagar(chave, fatura, "20.00", "BRL").status()).isEqualTo(201);
        assertThat(pagar(chave, fatura, "20.00", "BRL").status()).isEqualTo(200);
        assertThat(pagar(chave, fatura, "21.00", "BRL").status()).isEqualTo(409);
        assertThat(pagar(UUID.randomUUID(), fatura, "31.00", "BRL").status()).isEqualTo(422);

        assertThat(chamadas("credit.payments", "applied", "none")).isEqualTo(aplicados + 1);
        assertThat(chamadas("credit.payments", "replayed", "none")).isEqualTo(duplicados + 1);
        assertThat(chamadas("credit.payments", "refused", "key_conflict")).isEqualTo(conflitos + 1);
        assertThat(chamadas("credit.payments", "refused", "exceeds_invoice_balance")).isEqualTo(acima + 1);
    }

    @Test
    void publicacoesPendentesTemUmGaugePorStatusNaoConcluidoIgualAoBanco() {
        var gauges = meters.find("credit.events.publications.pending").gauges();

        assertThat(gauges).extracting(gauge -> gauge.getId().getTag("status"))
                .containsExactlyInAnyOrder("published", "processing", "failed", "resubmitted", "abandoned");
        assertThat(gauges).allSatisfy(gauge -> {
            assertThat(gauge.getId().getBaseUnit()).isEqualTo("publications");
            assertThat(gauge.getId().getTags()).hasSize(1);
        });

        // Uma publicação falha inserida à mão: o gauge lê o banco a cada coleta.
        var id = UUID.randomUUID();
        jdbc.sql("""
                insert into event_publication (id, listener_id, event_type, serialized_event, publication_date,
                    status, completion_attempts)
                values (:id, 'teste.metricas', 'java.lang.String', '"x"', now(), 'FAILED', 1)""")
                .param("id", id).update();
        try {
            assertThat(gauges).allSatisfy(gauge -> assertThat((long) gauge.value()).isEqualTo(
                    jdbc.sql("select count(*) from event_publication where status = :status")
                            .param("status", gauge.getId().getTag("status").toUpperCase())
                            .query(Long.class).single()));
            assertThat(gauges.stream().filter(gauge -> "failed".equals(gauge.getId().getTag("status")))
                    .mapToDouble(Gauge::value).sum()).isGreaterThanOrEqualTo(1);
        } finally {
            jdbc.sql("delete from event_publication where id = :id").param("id", id).update();
        }
    }

    @Test
    void timersDeNegocioSoTemTagsDeConjuntoFechado() {
        clienteComConta("10.00");

        assertThat(meters.find("credit.customer.registrations").timers()).isNotEmpty()
                .allSatisfy(timer -> assertThat(timer.getId().getTags())
                        .extracting(tag -> tag.getKey())
                        .containsOnly("outcome", "reason", "error", "module.identifier"));
    }
}
