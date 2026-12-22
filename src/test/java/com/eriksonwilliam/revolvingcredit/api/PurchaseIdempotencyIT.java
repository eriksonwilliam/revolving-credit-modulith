package com.eriksonwilliam.revolvingcredit.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** Idempotência de compra ponta a ponta contra HTTP e PostgreSQL real. */
class PurchaseIdempotencyIT extends ApiIntegrationTest {

    private static final String DONO_A = "purchase-idempotency-a";
    private static final String DONO_B = "purchase-idempotency-b";

    private static Map<String, Object> pedido(UUID cliente, String valor, String moeda) {
        return Map.of("customerId", cliente, "amount", new BigDecimal(valor), "currency", moeda);
    }

    private long compras(UUID cliente) {
        return jdbc.sql("select count(*) from purchase where customer_id = :customerId")
                .param("customerId", cliente).query(Long.class).single();
    }

    private long reservas(UUID cliente) {
        return jdbc.sql("""
                select count(*)
                from account_limit_reservation r
                join account a on a.id = r.account_id
                where a.customer_id = :customerId
                """)
                .param("customerId", cliente).query(Long.class).single();
    }

    private long chaves(String dono, UUID chave) {
        return jdbc.sql("""
                select count(*) from purchase_idempotency
                where owner_subject = :ownerSubject and idempotency_key = :idempotencyKey
                """)
                .param("ownerSubject", dono)
                .param("idempotencyKey", chave)
                .query(Long.class).single();
    }

    private long chaves(String dono) {
        return jdbc.sql("select count(*) from purchase_idempotency where owner_subject = :ownerSubject")
                .param("ownerSubject", dono).query(Long.class).single();
    }

    private BigDecimal reservado(UUID cliente) {
        return jdbc.sql("select reserved_amount from account where customer_id = :customerId")
                .param("customerId", cliente).query(BigDecimal.class).single();
    }

    private BigDecimal saldoDevedor(UUID cliente) {
        return jdbc.sql("select outstanding_balance from account where customer_id = :customerId")
                .param("customerId", cliente).query(BigDecimal.class).single();
    }

    @Test
    void headerAusenteOuMalformadoEh400SemEfeito() {
        var dono = "purchase-idempotency-header-" + UUID.randomUUID();
        var cliente = UUID.randomUUID();
        var corpo = pedido(cliente, "10.00", "BRL");

        assertThat(postComo(dono, "/purchases", corpo).status()).isEqualTo(400);
        assertThat(postComo(dono, "/purchases", corpo, Map.of("Idempotency-Key", "nao-e-uuid")).status())
                .isEqualTo(400);

        assertThat(compras(cliente)).isZero();
        assertThat(reservas(cliente)).isZero();
        assertThat(chaves(dono)).isZero();
    }

    @Test
    void replayDevolveMesmoIdSemNovaCompraOuReserva() {
        var cliente = clienteComContaComo(DONO_A, "1000.00");
        var chave = UUID.randomUUID();

        var primeira = comprarComChave(DONO_A, chave, cliente, "400.00", "BRL");
        var reservadoDepoisDaPrimeira = reservado(cliente);
        var saldoDepoisDaPrimeira = saldoDevedor(cliente);
        var replay = comprarComChave(DONO_A, chave, cliente, "400.00", "BRL");

        assertThat(primeira.status()).isEqualTo(201);
        assertThat(replay.status()).isEqualTo(200);
        assertThat(replay.json().get("purchaseId").asString())
                .isEqualTo(primeira.json().get("purchaseId").asString());
        assertThat(compras(cliente)).isEqualTo(1);
        assertThat(reservas(cliente)).isEqualTo(1);
        assertThat(reservado(cliente)).isEqualByComparingTo(reservadoDepoisDaPrimeira);
        assertThat(saldoDevedor(cliente)).isEqualByComparingTo(saldoDepoisDaPrimeira);
        assertThat(chaves(DONO_A, chave)).isEqualTo(1);
    }

    @Test
    void qualquerCampoDoPedidoDiferenteComMesmaChaveEh409SemEfeito() {
        var cliente = clienteComContaComo(DONO_A, "1000.00");
        var outroCliente = clienteComContaComo(DONO_A, "1000.00");
        var chave = UUID.randomUUID();
        var original = comprarComChave(DONO_A, chave, cliente, "100.00", "BRL");
        var reservadoOriginal = reservado(cliente);

        var valorDiferente = comprarComChave(DONO_A, chave, cliente, "101.00", "BRL");
        var moedaDiferente = comprarComChave(DONO_A, chave, cliente, "100.00", "USD");
        var clienteDiferente = comprarComChave(DONO_A, chave, outroCliente, "100.00", "BRL");

        for (var conflito : List.of(valorDiferente, moedaDiferente, clienteDiferente)) {
            assertThat(conflito.status()).isEqualTo(409);
            assertThat(conflito.contentType()).contains("application/problem+json");
            assertThat(conflito.json().get("reason").asString()).isEqualTo("KEY_CONFLICT");
        }
        assertThat(compras(cliente)).isEqualTo(1);
        assertThat(reservas(cliente)).isEqualTo(1);
        assertThat(reservado(cliente)).isEqualByComparingTo(reservadoOriginal);
        assertThat(compras(outroCliente)).isZero();
        assertThat(reservas(outroCliente)).isZero();
        assertThat(original.status()).isEqualTo(201);
    }

    @Test
    void duasRequisicoesConcorrentesComMesmaChaveCriamUmaCompraEUmaReserva() throws Exception {
        var cliente = clienteComContaComo(DONO_A, "1000.00");
        var chave = UUID.randomUUID();
        var prontas = new CountDownLatch(2);
        var largada = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var respostas = new ArrayList<java.util.concurrent.Future<Resposta>>();
            for (int i = 0; i < 2; i++) {
                respostas.add(executor.submit(() -> {
                    prontas.countDown();
                    if (!largada.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("as duas chamadas não chegaram à largada");
                    }
                    return comprarComChave(DONO_A, chave, cliente, "250.00", "BRL");
                }));
            }
            assertThat(prontas.await(10, TimeUnit.SECONDS)).isTrue();
            largada.countDown();
            var primeira = respostas.get(0).get(20, TimeUnit.SECONDS);
            var segunda = respostas.get(1).get(20, TimeUnit.SECONDS);

            assertThat(List.of(primeira.status(), segunda.status())).containsExactlyInAnyOrder(201, 200);
            assertThat(primeira.json().get("purchaseId").asString())
                    .isEqualTo(segunda.json().get("purchaseId").asString());
        }

        assertThat(compras(cliente)).isEqualTo(1);
        assertThat(reservas(cliente)).isEqualTo(1);
        assertThat(reservado(cliente)).isEqualByComparingTo("250.00");
        assertThat(chaves(DONO_A, chave)).isEqualTo(1);
    }

    @Test
    void recusaReverteChaveEPermiteReutilizaLa() {
        var cliente = clienteComContaComo(DONO_A, "100.00");
        var chave = UUID.randomUUID();

        var recusada = comprarComChave(DONO_A, chave, cliente, "100.01", "BRL");

        assertThat(recusada.status()).isEqualTo(422);
        assertThat(recusada.json().get("reason").asString()).isEqualTo("INSUFFICIENT_AVAILABLE_LIMIT");
        assertThat(compras(cliente)).isZero();
        assertThat(reservas(cliente)).isZero();
        assertThat(chaves(DONO_A, chave)).isZero();

        var aceita = comprarComChave(DONO_A, chave, cliente, "100.00", "BRL");

        assertThat(aceita.status()).isEqualTo(201);
        assertThat(compras(cliente)).isEqualTo(1);
        assertThat(reservas(cliente)).isEqualTo(1);
        assertThat(chaves(DONO_A, chave)).isEqualTo(1);
    }

    @Test
    void mesmaChavePodeSerUsadaPorOutroDonoSemRevelarOuReivindicarChaveAlheia() {
        var clienteA = clienteComContaComo(DONO_A, "1000.00");
        var clienteB = clienteComContaComo(DONO_B, "1000.00");
        var chave = UUID.randomUUID();

        var primeira = comprarComChave(DONO_A, chave, clienteA, "100.00", "BRL");
        var acessoAlheio = comprarComChave(DONO_B, chave, clienteA, "100.00", "BRL");
        var compraDoOutroDono = comprarComChave(DONO_B, chave, clienteB, "100.00", "BRL");
        var replayDonoA = comprarComChave(DONO_A, chave, clienteA, "100.00", "BRL");

        assertThat(primeira.status()).isEqualTo(201);
        assertThat(acessoAlheio.status()).isEqualTo(404);
        assertThat(acessoAlheio.corpo()).doesNotContain(chave.toString(),
                primeira.json().get("purchaseId").asString());
        assertThat(compraDoOutroDono.status()).isEqualTo(201);
        assertThat(compraDoOutroDono.json().get("purchaseId").asString())
                .isNotEqualTo(primeira.json().get("purchaseId").asString());
        assertThat(replayDonoA.status()).isEqualTo(200);
        assertThat(replayDonoA.json().get("purchaseId").asString())
                .isEqualTo(primeira.json().get("purchaseId").asString());
        assertThat(chaves(DONO_A, chave)).isEqualTo(1);
        assertThat(chaves(DONO_B, chave)).isEqualTo(1);
        assertThat(compras(clienteA)).isEqualTo(1);
        assertThat(compras(clienteB)).isEqualTo(1);
        assertThat(reservas(clienteA)).isEqualTo(1);
        assertThat(reservas(clienteB)).isEqualTo(1);
    }
}
