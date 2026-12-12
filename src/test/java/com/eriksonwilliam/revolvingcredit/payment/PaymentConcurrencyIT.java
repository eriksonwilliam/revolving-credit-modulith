package com.eriksonwilliam.revolvingcredit.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.eriksonwilliam.revolvingcredit.billing.application.InvoiceClosingRefusedException;
import com.eriksonwilliam.revolvingcredit.payment.application.PaymentResult;
import com.eriksonwilliam.revolvingcredit.payment.domain.PaymentExceedsInvoiceBalanceException;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Pagamentos concorrentes de verdade: threads de plataforma separadas, cada uma
 * com sua transação e conexão, liberadas juntas por latch.
 */
class PaymentConcurrencyIT extends PaymentIntegrationTest {

    @Autowired
    private TransactionTemplate transaction;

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

    @RepeatedTest(5)
    void mesmaChaveEmPedidosSimultaneosBaixaUmaVezSo() throws Exception {
        var cliente = clienteComLimite("1000");
        comprar(cliente, "400");
        var fatura = fecharEAguardarFaturaAPagar(cliente);
        var chave = UUID.randomUUID();
        var tarefas = new ArrayList<Callable<PaymentResult>>();
        for (int i = 0; i < 4; i++) {
            tarefas.add(() -> pagar(chave, fatura, "150"));
        }

        var ids = new HashSet<UUID>();
        int novos = 0;
        for (var futuro : disputar(tarefas)) {
            var resultado = futuro.get();
            ids.add(resultado.paymentId());
            novos += resultado.replayed() ? 0 : 1;
        }

        assertThat(ids).hasSize(1);
        assertThat(novos).isEqualTo(1);
        assertThat(valor(cliente, "outstanding_balance")).isEqualTo(new BigDecimal("250.00"));
        assertThat(count("select count(*) from account_payment")).isEqualTo(1);
        await().atMost(ESPERA).until(() -> paymentAppliedConsumer.received().size() == 1);
        assertThat(count("select count(*) from event_publication where " + DO_PAGAMENTO)).isEqualTo(1);
    }

    @RepeatedTest(5)
    void pagamentosSimultaneosDaMesmaFaturaNuncaPassamDoSaldo() throws Exception {
        var cliente = clienteComLimite("1000");
        comprar(cliente, "400");
        var fatura = fecharEAguardarFaturaAPagar(cliente);
        var tarefas = new ArrayList<Callable<PaymentResult>>();
        for (int i = 0; i < 4; i++) {
            tarefas.add(() -> pagar(UUID.randomUUID(), fatura, "150"));
        }

        int aceitos = 0;
        int recusados = 0;
        for (var futuro : disputar(tarefas)) {
            try {
                futuro.get();
                aceitos++;
            } catch (ExecutionException falha) {
                assertThat(falha.getCause()).isInstanceOf(PaymentExceedsInvoiceBalanceException.class);
                recusados++;
            }
        }

        assertThat(aceitos).isEqualTo(2);
        assertThat(recusados).isEqualTo(2);
        assertThat(pagoNaFatura(fatura)).isEqualTo(new BigDecimal("300.00"));
        assertThat(valor(cliente, "outstanding_balance")).isEqualTo(new BigDecimal("100.00"));
        assertThat(soma("select sum(amount) from account_payment")).isEqualTo(new BigDecimal("300.00"));
    }

    /**
     * Propriedade com pagamentos da fatura anterior disputando a conta com compras
     * e fechamentos de novos ciclos: saldo = faturado - pago, saldo + reservado =
     * comprado - pago e cada pagamento aceito foi baixado exatamente uma vez.
     */
    @RepeatedTest(5)
    void pagamentosDuranteFechamentoDeNovoCicloMantemOsTotais() throws Exception {
        var cliente = clienteComLimite("100000");
        comprar(cliente, "400");
        var fatura = fecharEAguardarFaturaAPagar(cliente);
        comprar(cliente, "10");
        var tarefas = new ArrayList<Callable<Object>>();
        for (int i = 0; i < 4; i++) {
            tarefas.add(() -> pagar(UUID.randomUUID(), fatura, "50"));
        }
        for (int i = 0; i < 6; i++) {
            var valor = "%d.%02d".formatted(1 + i, i);
            tarefas.add(() -> comprar(cliente, valor));
        }
        for (int i = 0; i < 2; i++) {
            tarefas.add(() -> {
                try {
                    return closeInvoice.execute(cliente, corteAgora());
                } catch (InvoiceClosingRefusedException corteJaUltrapassado) {
                    return corteJaUltrapassado.reason();
                }
            });
        }
        for (var futuro : disputar(tarefas)) {
            futuro.get();
        }

        var pago = soma("select coalesce(sum(amount), 0) from invoice_payment");
        assertThat(pago).isEqualTo(new BigDecimal("200.00"));
        assertThat(soma("select coalesce(sum(amount), 0) from account_payment")).isEqualTo(pago);
        assertThat(count("select count(*) from invoice_payment p join account_payment a on a.id = p.id"))
                .as("cada pagamento baixado exatamente uma vez").isEqualTo(4);
        var faturado = soma("select sum(total) from invoice");
        var comprado = soma("select sum(amount) from purchase");
        assertThat(valor(cliente, "outstanding_balance")).isEqualTo(faturado.subtract(pago));
        assertThat(valor(cliente, "outstanding_balance").add(valor(cliente, "reserved_amount")))
                .isEqualTo(comprado.subtract(pago));
        assertThat(valor(cliente, "available"))
                .isEqualTo(new BigDecimal("100000.00").subtract(comprado).add(pago));
    }

    /**
     * Determinístico: o fechamento do novo ciclo segura o lock da conta; o
     * pagamento da fatura anterior espera e é baixado depois, sem perder nenhum
     * dos dois efeitos.
     */
    @Test
    void pagamentoQueEsperaOFechamentoEhAplicadoDepoisSemPerderEfeito() throws Exception {
        var cliente = clienteComLimite("1000");
        comprar(cliente, "400");
        var fatura = fecharEAguardarFaturaAPagar(cliente);
        comprar(cliente, "70");
        var fechamentoFeito = new CountDownLatch(1);
        var liberarCommit = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var fechamento = executor.submit(() -> transaction.execute(status -> {
                var nova = closeInvoice.execute(cliente, corteAgora());
                fechamentoFeito.countDown();
                aguardar(liberarCommit);
                return nova;
            }));
            fechamentoFeito.await();
            var pagamento = executor.submit(() -> pagar(UUID.randomUUID(), fatura, "150"));
            try {
                await().atMost(ESPERA).until(() -> count("""
                        select count(*) from pg_stat_activity
                        where wait_event_type = 'Lock' and datname = current_database()""") >= 1);
                assertThat(pagamento.isDone()).as("o pagamento espera o lock").isFalse();
            } finally {
                liberarCommit.countDown();
            }
            assertThat(fechamento.get().total()).isEqualTo(Money.of(
                    new BigDecimal("70"), "BRL"));
            assertThat(pagamento.get().remaining().amount()).isEqualTo(new BigDecimal("250.00"));
        }

        assertThat(valor(cliente, "outstanding_balance")).isEqualTo(new BigDecimal("320.00"));
        assertThat(valor(cliente, "reserved_amount")).isEqualTo(new BigDecimal("0.00"));
        assertThat(valor(cliente, "available")).isEqualTo(new BigDecimal("680.00"));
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
