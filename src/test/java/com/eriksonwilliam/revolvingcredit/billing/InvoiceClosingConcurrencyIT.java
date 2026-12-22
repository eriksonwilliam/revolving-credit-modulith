package com.eriksonwilliam.revolvingcredit.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.eriksonwilliam.revolvingcredit.billing.application.InvoiceClosingRefusedException;
import com.eriksonwilliam.revolvingcredit.billing.domain.Invoice;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Fechamentos e compras concorrentes de verdade: threads de plataforma
 * separadas, cada uma com sua transação e conexão, liberadas juntas por latch.
 */
class InvoiceClosingConcurrencyIT extends BillingIntegrationTest {

    @Autowired
    private TransactionTemplate transaction;

    /** Dispara as tarefas juntas e devolve os resultados na ordem de submissão. */
    private <T> List<Future<T>> disputar(List<Callable<T>> tarefas) throws InterruptedException {
        var prontas = new CountDownLatch(tarefas.size());
        var largada = new CountDownLatch(1);
        var futuros = new ArrayList<Future<T>>();
        try (var executor = Executors.newFixedThreadPool(tarefas.size())) {
            for (var tarefa : tarefas) {
                futuros.add(executor.submit(() -> {
                    prontas.countDown();
                    largada.await();
                    return tarefa.call();
                }));
            }
            prontas.await();
            largada.countDown();
        }
        return futuros;
    }

    private BigDecimal soma(String sql) {
        return jdbc.sql(sql).query(BigDecimal.class).single();
    }

    @RepeatedTest(5)
    void fechamentosSimultaneosDoMesmoCicloGeramUmaFaturaEUmEvento() throws Exception {
        var cliente = clienteComLimite("1000");
        comprar(cliente, "100");
        comprar(cliente, "250.50");
        var corte = corteAgora();
        var tarefas = new ArrayList<Callable<Invoice>>();
        for (int i = 0; i < 4; i++) {
            tarefas.add(() -> closeInvoice.execute(cliente, corte));
        }

        var ids = new HashSet<UUID>();
        for (var futuro : disputar(tarefas)) {
            var fatura = futuro.get();
            ids.add(fatura.id().value());
            assertThat(fatura.total().amount()).isEqualTo(new BigDecimal("350.50"));
        }

        assertThat(ids).hasSize(1);
        assertThat(faturas(cliente)).isEqualTo(1);
        assertThat(valor(cliente, "outstanding_balance")).isEqualTo(new BigDecimal("350.50"));
        assertThat(valor(cliente, "reserved_amount")).isEqualTo(new BigDecimal("0.00"));
        await().atMost(ESPERA).until(() -> count(
                "select count(*) from payable_invoice where customer_id = '" + cliente + "'") == 1);
        assertThat(count("select count(*) from event_publication where " + DO_FECHAMENTO)).isEqualTo(1);
    }

    /**
     * Propriedade com compras disputando o lock com fechamentos de ciclos
     * sucessivos: cada compra é cobrada no máximo uma vez, saldo é a soma das
     * faturas, saldo + reservado é a soma das compras e o disponível fecha.
     */
    @RepeatedTest(5)
    void comprasDuranteFechamentosSaoCobradasNoMaximoUmaVezEOsTotaisFecham() throws Exception {
        var cliente = clienteComLimite("100000");
        for (int i = 0; i < 5; i++) {
            comprar(cliente, "10");
        }
        var tarefas = new ArrayList<Callable<Object>>();
        for (int i = 0; i < 12; i++) {
            var valor = "%d.%02d".formatted(1 + i, i);
            tarefas.add(() -> comprar(cliente, valor));
        }
        for (int i = 0; i < 4; i++) {
            tarefas.add(() -> {
                try {
                    return closeInvoice.execute(cliente, corteAgora());
                } catch (InvoiceClosingRefusedException corteJaUltrapassado) {
                    // Dois fechamentos podem pegar cortes fora de ordem; o mais antigo é recusado.
                    return corteJaUltrapassado.reason();
                }
            });
        }
        for (var futuro : disputar(tarefas)) {
            var resultado = futuro.get();
            if (resultado instanceof InvoiceClosingRefusedException.Reason motivo) {
                assertThat(motivo).isEqualTo(InvoiceClosingRefusedException.Reason.CYCLE_END_NOT_AFTER_LAST_CLOSED);
            }
        }
        closeInvoice.execute(cliente, corteAgora());

        assertThat(count("select count(*) from invoice_line")).as("cada compra em no máximo uma fatura")
                .isEqualTo(count("select count(distinct purchase_id) from invoice_line"));
        assertThat(count("select count(*) from purchase")).isEqualTo(17);
        assertThat(count("select count(*) from invoice_line")).as("todas cobradas depois do último fechamento")
                .isEqualTo(17);
        assertThat(count("""
                select count(*) from invoice_line l join invoice i on i.id = l.invoice_id
                where l.purchased_at >= i.cycle_end""")).isZero();
        var somaDasCompras = soma("select sum(amount) from purchase");
        assertThat(soma("select sum(total) from invoice")).isEqualTo(somaDasCompras);
        assertThat(valor(cliente, "outstanding_balance")).isEqualTo(somaDasCompras);
        assertThat(valor(cliente, "reserved_amount")).isEqualTo(new BigDecimal("0.00"));
        assertThat(valor(cliente, "available")).isEqualTo(new BigDecimal("100000.00").subtract(somaDasCompras));
        assertThat(count("select count(*) from invoice where total is null")).isZero();
    }

    /**
     * Determinístico: o fechamento segura o lock da conta; a compra que chega
     * nesse momento espera, recebe um instante posterior ao corte e fica para o
     * ciclo seguinte.
     */
    @Test
    void compraQueEsperaOFechamentoFicaParaOCicloSeguinte() throws Exception {
        var cliente = clienteComLimite("1000");
        var antes = comprar(cliente, "100");
        var corte = corteAgora();
        var fechamentoFeito = new CountDownLatch(1);
        var liberarCommit = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var fechamento = executor.submit(() -> transaction.execute(status -> {
                var fatura = closeInvoice.execute(cliente, corte);
                fechamentoFeito.countDown();
                aguardar(liberarCommit);
                return fatura;
            }));
            fechamentoFeito.await();
            var compra = executor.submit(() -> comprar(cliente, "40"));
            await().atMost(ESPERA).until(() -> count("""
                    select count(*) from pg_stat_activity
                    where wait_event_type = 'Lock' and datname = current_database()""") >= 1);
            assertThat(compra.isDone()).as("a compra espera o lock da conta").isFalse();

            liberarCommit.countDown();
            var fatura = fechamento.get();
            var depois = compra.get();

            assertThat(comprasNaFatura(fatura.id().value())).containsExactly(antes);
            var reservadaEm = jdbc.sql("select created_at from account_limit_reservation where id = :id")
                    .param("id", depois).query(Timestamp.class).single().toInstant();
            assertThat(reservadaEm).isAfter(corte);
            assertThat(valor(cliente, "outstanding_balance")).isEqualTo(new BigDecimal("100.00"));
            assertThat(valor(cliente, "reserved_amount")).isEqualTo(new BigDecimal("40.00"));

            var seguinte = closeInvoice.execute(cliente, corteAgora());
            assertThat(comprasNaFatura(seguinte.id().value())).containsExactly(depois);
        }
    }

    @Test
    void fechamentoNaoBloqueiaOutraConta() throws Exception {
        var cliente = clienteComLimite("1000");
        var outro = clienteComLimite("1000");
        var fechamentoFeito = new CountDownLatch(1);
        var liberarCommit = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var fechamento = executor.submit(() -> transaction.execute(status -> {
                var fatura = closeInvoice.execute(cliente, corteAgora());
                fechamentoFeito.countDown();
                aguardar(liberarCommit);
                return fatura;
            }));
            fechamentoFeito.await();

            try {
                var compra = executor.submit(() -> comprar(outro, "10"));
                assertThat(compra.get(ESPERA.toSeconds(), TimeUnit.SECONDS)).isNotNull();
            } finally {
                liberarCommit.countDown();
            }
            fechamento.get();
        }
    }

    private static void aguardar(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException interrompido) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrompido);
        }
    }
}
