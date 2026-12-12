package com.eriksonwilliam.revolvingcredit.purchase;

import static org.assertj.core.api.Assertions.assertThat;

import com.eriksonwilliam.revolvingcredit.purchase.application.PurchaseRefusedException;
import com.eriksonwilliam.revolvingcredit.purchase.application.PurchaseRefusedException.Reason;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

/**
 * Compras concorrentes de verdade: threads de plataforma separadas, cada uma
 * com sua transação e conexão, liberadas ao mesmo tempo por um latch.
 */
class PurchaseConcurrencyIT extends PurchaseIntegrationTest {

    private record Resultado(int autorizadas, int recusadasPorLimite) {
    }

    /** Dispara as compras juntas e devolve quantas passaram e quantas foram recusadas por limite. */
    private Resultado disputar(UUID cliente, List<String> valores) throws Exception {
        var prontas = new CountDownLatch(valores.size());
        var largada = new CountDownLatch(1);
        var futuros = new ArrayList<Future<UUID>>();

        try (var executor = Executors.newFixedThreadPool(valores.size())) {
            for (var valor : valores) {
                futuros.add(executor.submit(() -> {
                    prontas.countDown();
                    largada.await();
                    return comprar(cliente, valor);
                }));
            }
            prontas.await();
            largada.countDown();

            int autorizadas = 0;
            int recusadas = 0;
            for (var futuro : futuros) {
                try {
                    futuro.get();
                    autorizadas++;
                } catch (ExecutionException falha) {
                    assertThat(falha.getCause()).isInstanceOfSatisfying(PurchaseRefusedException.class,
                            erro -> assertThat(erro.reason()).isEqualTo(Reason.INSUFFICIENT_AVAILABLE_LIMIT));
                    recusadas++;
                }
            }
            return new Resultado(autorizadas, recusadas);
        }
    }

    private BigDecimal somaDasCompras() {
        return jdbc.sql("select coalesce(sum(amount), 0) from purchase").query(BigDecimal.class).single();
    }

    private BigDecimal somaDasReservas() {
        return jdbc.sql("select coalesce(sum(amount), 0) from account_limit_reservation")
                .query(BigDecimal.class).single();
    }

    @RepeatedTest(5)
    void duasComprasDisputandoOMesmoLimiteSoUmaPassa() throws Exception {
        var cliente = clienteComLimite("1000");

        var resultado = disputar(cliente, List.of("600", "600"));

        assertThat(resultado.autorizadas()).isEqualTo(1);
        assertThat(resultado.recusadasPorLimite()).isEqualTo(1);
        var conta = conta(cliente);
        assertThat(conta.get("reserved_amount")).isEqualTo(new BigDecimal("600.00"));
        assertThat(conta.get("available")).isEqualTo(new BigDecimal("400.00"));
        assertThat(count("select count(*) from purchase")).isEqualTo(1);
        assertThat(count("select count(*) from account_limit_reservation")).isEqualTo(1);
    }

    @Test
    void dezComprasDe150NumLimiteDe1000AutorizamExatamenteSeis() throws Exception {
        var cliente = clienteComLimite("1000");

        var resultado = disputar(cliente, Collections.nCopies(10, "150"));

        assertThat(resultado.autorizadas()).isEqualTo(6);
        assertThat(resultado.recusadasPorLimite()).isEqualTo(4);
        var conta = conta(cliente);
        assertThat(conta.get("reserved_amount")).isEqualTo(new BigDecimal("900.00"));
        assertThat(somaDasCompras()).isEqualByComparingTo(somaDasReservas()).isEqualByComparingTo("900");
        assertThat((BigDecimal) conta.get("available")).isNotNegative();
        assertThat(count("select count(*) from purchase")).isEqualTo(6);
    }

    @Test
    void comprasQueCabemJuntasPassamTodasMesmoDisputandoAConta() throws Exception {
        var cliente = clienteComLimite("1000");

        var resultado = disputar(cliente, List.of("400", "400"));

        // Com lock, a segunda espera e decide sobre o disponível atualizado: não há
        // recusa espúria por colisão, como haveria com controle otimista.
        assertThat(resultado.autorizadas()).isEqualTo(2);
        assertThat(conta(cliente).get("reserved_amount")).isEqualTo(new BigDecimal("800.00"));
        assertThat(somaDasCompras()).isEqualByComparingTo(somaDasReservas());
    }

    @Test
    void contasDiferentesNaoSeBloqueiam() throws Exception {
        var ana = clienteComLimite("1000");
        var bia = clienteComLimite("1000");
        var prontas = new CountDownLatch(2);
        var largada = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var compraAna = executor.submit(() -> {
                prontas.countDown();
                largada.await();
                return comprar(ana, "1000");
            });
            var compraBia = executor.submit(() -> {
                prontas.countDown();
                largada.await();
                return comprar(bia, "1000");
            });
            prontas.await();
            largada.countDown();

            assertThat(compraAna.get()).isNotNull();
            assertThat(compraBia.get()).isNotNull();
        }
        assertThat(conta(ana).get("available")).isEqualTo(new BigDecimal("0.00"));
        assertThat(conta(bia).get("available")).isEqualTo(new BigDecimal("0.00"));
    }
}
