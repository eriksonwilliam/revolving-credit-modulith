package com.eriksonwilliam.revolvingcredit.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * O dono vem do {@code sub} do token e cada módulo consulta o vínculo antes de
 * agir. Para outro dono, a resposta é a mesma de recurso inexistente, sem
 * revelar existência e sem gravar compra, fatura, pagamento ou aprovação.
 */
class OwnershipIT extends ApiIntegrationTest {

    private static final String OUTRO_DONO = "outro-dono";

    private static void assertMesmo404(Resposta suspeita, Resposta inexistente, UUID... ids) {
        assertThat(suspeita.status()).isEqualTo(404);
        assertThat(inexistente.status()).isEqualTo(404);
        assertThat(suspeita.contentType()).isEqualTo(inexistente.contentType());
        var corpoSuspeito = suspeita.corpo();
        var corpoInexistente = inexistente.corpo();
        for (var id : ids) {
            corpoSuspeito = corpoSuspeito.replace(id.toString(), "<id>");
            corpoInexistente = corpoInexistente.replace(id.toString(), "<id>");
        }
        assertThat(corpoSuspeito).isEqualTo(corpoInexistente);
        assertThat(suspeita.json().get("title").asString()).isNotBlank();
        assertThat(suspeita.corpo()).doesNotContain(OUTRO_DONO, "sujeito-api", "dono",
                "Exception", "com.eriksonwilliam", "select ", "insert ");
    }

    private long contar(String sql, UUID id) {
        return jdbc.sql(sql).param("id", id).query(Long.class).single();
    }

    @Test
    void subjectDoJwtEhOGravadoComoDonoDoCliente() {
        var sufixo = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        var email = "dono-" + sufixo.toLowerCase() + "@example.com";
        var resposta = postComo("dono-real", "/customers", java.util.Map.of(
                "name", "Cliente Dono", "email", email, "documentCountry", "BR", "documentNumber", sufixo,
                "ownerSubject", "tentativa-de-spoof"));

        assertThat(resposta.status()).isEqualTo(201);
        var id = UUID.fromString(resposta.json().get("customerId").asString());
        assertThat(jdbc.sql("select owner_subject from customer where id = :id")
                .param("id", id).query(String.class).single()).isEqualTo("dono-real");
        assertThat(jdbc.sql("select count(*) from customer where owner_subject = :owner")
                .param("owner", "tentativa-de-spoof").query(Long.class).single()).isZero();
    }

    @Test
    void outroDonoRecebe404IgualAAoInexistenteESemEfeitoEmTodasAsRotas() {
        var cliente = clienteComConta("1000.00");
        aguardar(201, () -> comprar(cliente, "400.00", "BRL"));
        var fatura = faturaAPagar(cliente);
        var desconhecido = UUID.randomUUID();

        assertMesmo404(getComo(OUTRO_DONO, "/accounts/" + cliente),
                getComo(OUTRO_DONO, "/accounts/" + desconhecido), cliente, desconhecido);
        assertMesmo404(aprovarComo(OUTRO_DONO, cliente, "2000.00"),
                aprovarComo(OUTRO_DONO, desconhecido, "2000.00"), cliente, desconhecido);
        assertMesmo404(comprarComo(OUTRO_DONO, cliente, "10.00", "BRL"),
                comprarComo(OUTRO_DONO, desconhecido, "10.00", "BRL"), cliente, desconhecido);
        assertMesmo404(fecharComo(OUTRO_DONO, cliente, corteAgora()),
                fecharComo(OUTRO_DONO, desconhecido, corteAgora()), cliente, desconhecido);
        assertMesmo404(getComo(OUTRO_DONO, "/payable-invoices/" + fatura),
                getComo(OUTRO_DONO, "/payable-invoices/" + desconhecido), fatura, desconhecido);
        var chave = UUID.randomUUID();
        assertMesmo404(pagarComo(OUTRO_DONO, chave, fatura, "100.00", "BRL"),
                pagarComo(OUTRO_DONO, UUID.randomUUID(), desconhecido, "100.00", "BRL"), fatura, desconhecido);

        assertThat(contar("select count(*) from purchase where customer_id = :id", cliente)).isEqualTo(1);
        assertThat(contar("select count(*) from invoice where customer_id = :id", cliente)).isEqualTo(1);
        assertThat(contar("select count(*) from invoice_payment where invoice_id = :id", fatura)).isZero();
        var conta = get("/accounts/" + cliente);
        assertThat(decimal(conta, "reserved")).isEqualByComparingTo("0");
        assertThat(decimal(conta, "outstandingBalance")).isEqualByComparingTo("400.00");
        assertThat(decimal(conta, "available")).isEqualByComparingTo("600.00");

        // A chave tentada pelo outro dono não foi reivindicada: o dono ainda paga com ela.
        assertThat(pagar(chave, fatura, "100.00", "BRL").status()).isEqualTo(201);
    }

    @Test
    void outroDonoNaoAprovaLimiteNemFechaCicloDeClienteAlheio() {
        var clienteSemLimite = cadastrar();
        assertThat(aprovarComo(OUTRO_DONO, clienteSemLimite, "100.00").status()).isEqualTo(404);
        assertThat(aguardar(200, () -> aprovar(clienteSemLimite, "100.00")).status()).isEqualTo(200);
        assertThat(decimal(get("/accounts/" + clienteSemLimite), "totalLimit")).isEqualByComparingTo("100.00");

        var clienteComConta = clienteComConta("500.00");
        assertThat(comprar(clienteComConta, "100.00", "BRL").status()).isEqualTo(201);
        var corte = corteAgora();
        assertThat(fecharComo(OUTRO_DONO, clienteComConta, corte).status()).isEqualTo(404);
        assertThat(contar("select count(*) from invoice where customer_id = :id", clienteComConta)).isZero();
        assertThat(fechar(clienteComConta, corte).status()).isEqualTo(200);
        assertThat(contar("select count(*) from invoice where customer_id = :id", clienteComConta)).isEqualTo(1);
    }
}
