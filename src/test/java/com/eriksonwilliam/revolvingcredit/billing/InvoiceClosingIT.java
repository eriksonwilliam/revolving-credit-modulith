package com.eriksonwilliam.revolvingcredit.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.eriksonwilliam.revolvingcredit.billing.application.InvoiceClosingRefusedException;
import com.eriksonwilliam.revolvingcredit.billing.application.InvoiceClosingRefusedException.Reason;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.transaction.support.TransactionTemplate;

/** Fechamento de fatura ponta a ponta contra PostgreSQL real. */
class InvoiceClosingIT extends BillingIntegrationTest {

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private FailedEventPublications failedPublications;

    private static Money brl(String valor) {
        return Money.of(new BigDecimal(valor), "BRL");
    }

    private Map<String, Object> cabecalho(UUID fatura) {
        return jdbc.sql("select customer_id, cycle_end, currency, total, purchase_count from invoice where id = :id")
                .param("id", fatura).query().singleRow();
    }

    private Map<String, Object> publicacao() {
        return jdbc.sql("select serialized_event, status from event_publication where " + DO_FECHAMENTO)
                .query().singleRow();
    }

    @Test
    void somaAsComprasDoCicloETransformaReservaEmSaldoSemMudarODisponivel() {
        var cliente = clienteComLimite("1000");
        var compras = new UUID[] {comprar(cliente, "100"), comprar(cliente, "250.50"), comprar(cliente, "49.50")};
        var corte = corteAgora();
        var depoisDoCorte = comprar(cliente, "30");
        var disponivelAntes = valor(cliente, "available");

        var fatura = closeInvoice.execute(cliente, corte);

        assertThat(fatura.total()).isEqualTo(brl("400.00"));
        assertThat(fatura.purchaseCount()).isEqualTo(3);
        assertThat(comprasNaFatura(fatura.id().value())).containsExactly(compras).doesNotContain(depoisDoCorte);
        var cabecalho = cabecalho(fatura.id().value());
        assertThat(cabecalho.get("total")).isEqualTo(new BigDecimal("400.00"));
        assertThat(cabecalho.get("currency")).isEqualTo("BRL");
        assertThat(cabecalho.get("purchase_count")).isEqualTo(3);
        assertThat(valor(cliente, "outstanding_balance")).isEqualTo(new BigDecimal("400.00"));
        assertThat(valor(cliente, "reserved_amount")).isEqualTo(new BigDecimal("30.00"));
        assertThat(valor(cliente, "available")).isEqualTo(disponivelAntes).isEqualTo(new BigDecimal("570.00"));

        await().atMost(ESPERA).until(() -> invoiceClosedConsumer.received().size() == 1);
        assertThat(invoiceClosedConsumer.received().getFirst()).isEqualTo(new InvoiceClosed(
                fatura.id().value(), cliente, corte, brl("400.00"), 3, fatura.closedAt()));
    }

    @Test
    void faturaVaziaFechaComZeroEPublicaOEvento() {
        var cliente = clienteComLimite("1000");

        var fatura = closeInvoice.execute(cliente, corteAgora());

        assertThat(cabecalho(fatura.id().value()).get("total")).isEqualTo(new BigDecimal("0.00"));
        assertThat(cabecalho(fatura.id().value()).get("purchase_count")).isEqualTo(0);
        assertThat(comprasNaFatura(fatura.id().value())).isEmpty();
        assertThat(valor(cliente, "outstanding_balance")).isEqualTo(new BigDecimal("0.00"));
        await().atMost(ESPERA).until(() -> invoiceClosedConsumer.received().size() == 1);
        assertThat(invoiceClosedConsumer.received().getFirst().total()).isEqualTo(brl("0.00"));
        assertThat(invoiceClosedConsumer.received().getFirst().purchaseCount()).isZero();
    }

    @Test
    void fechamentoRepetidoDoMesmoCicloDevolveAMesmaFaturaSemNovoEventoNemNovoSaldo() {
        var cliente = clienteComLimite("1000");
        comprar(cliente, "100");
        var corte = corteAgora();
        var primeira = closeInvoice.execute(cliente, corte);
        await().atMost(ESPERA).until(() -> invoiceClosedConsumer.received().size() == 1);

        var segunda = closeInvoice.execute(cliente, corte);

        assertThat(segunda.id()).isEqualTo(primeira.id());
        assertThat(segunda.total()).isEqualTo(primeira.total());
        assertThat(segunda.lines()).isEqualTo(primeira.lines());
        assertThat(segunda.closedAt()).isEqualTo(primeira.closedAt());
        assertThat(faturas(cliente)).isEqualTo(1);
        assertThat(count("select count(*) from event_publication where " + DO_FECHAMENTO)).isEqualTo(1);
        assertThat(valor(cliente, "outstanding_balance")).isEqualTo(new BigDecimal("100.00"));
    }

    @Test
    void cicloSeguinteCobraSoAsComprasNovas() {
        var cliente = clienteComLimite("1000");
        comprar(cliente, "100");
        closeInvoice.execute(cliente, corteAgora());
        var nova = comprar(cliente, "70");

        var seguinte = closeInvoice.execute(cliente, corteAgora());

        assertThat(comprasNaFatura(seguinte.id().value())).containsExactly(nova);
        assertThat(seguinte.total()).isEqualTo(brl("70.00"));
        assertThat(valor(cliente, "outstanding_balance")).isEqualTo(new BigDecimal("170.00"));
        assertThat(valor(cliente, "reserved_amount")).isEqualTo(new BigDecimal("0.00"));
    }

    @Test
    void corteNoFuturoEhRecusadoSemNenhumEfeito() {
        var cliente = clienteComLimite("1000");
        comprar(cliente, "100");

        assertThatThrownBy(() -> closeInvoice.execute(cliente, Instant.now().plusSeconds(60)))
                .isInstanceOfSatisfying(InvoiceClosingRefusedException.class,
                        erro -> assertThat(erro.reason()).isEqualTo(Reason.CYCLE_END_IN_FUTURE));

        assertSemEfeito(cliente, "100.00");
    }

    @Test
    void corteNaoPosteriorAoUltimoFechadoEhRecusadoSemNenhumEfeito() {
        var cliente = clienteComLimite("1000");
        var anterior = corteAgora();
        var ultimo = corteAgora();
        closeInvoice.execute(cliente, ultimo);
        comprar(cliente, "100");

        assertThatThrownBy(() -> closeInvoice.execute(cliente, anterior))
                .isInstanceOfSatisfying(InvoiceClosingRefusedException.class,
                        erro -> assertThat(erro.reason()).isEqualTo(Reason.CYCLE_END_NOT_AFTER_LAST_CLOSED));

        assertThat(faturas(cliente)).isEqualTo(1);
        assertThat(valor(cliente, "reserved_amount")).isEqualTo(new BigDecimal("100.00"));
        assertThat(valor(cliente, "outstanding_balance")).isEqualTo(new BigDecimal("0.00"));
        assertThat(count("select count(*) from event_publication where " + DO_FECHAMENTO)).isEqualTo(1);
    }

    @Test
    void clienteSemContaEhRecusadoSemGravarFatura() {
        var cliente = UUID.randomUUID();

        assertThatThrownBy(() -> closeInvoice.execute(cliente, corteAgora()))
                .isInstanceOfSatisfying(InvoiceClosingRefusedException.class,
                        erro -> assertThat(erro.reason()).isEqualTo(Reason.ACCOUNT_NOT_FOUND));

        assertThat(faturas(cliente)).isZero();
        assertThat(count("select count(*) from event_publication where " + DO_FECHAMENTO)).isZero();
    }

    @Test
    void faturaEPublicacaoSaoGravadasNaMesmaTransacao() {
        var cliente = clienteComLimite("1000");
        comprar(cliente, "100");
        long[] publicacoesAntesDoRollback = new long[1];

        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            closeInvoice.execute(cliente, corteAgora());
            publicacoesAntesDoRollback[0] = count("select count(*) from event_publication where " + DO_FECHAMENTO);
            throw new IllegalStateException("falha simulada na transação");
        })).hasMessage("falha simulada na transação");

        assertThat(publicacoesAntesDoRollback[0]).isEqualTo(1);
        assertSemEfeito(cliente, "100.00");
        assertThat(invoiceClosedConsumer.received()).isEmpty();
    }

    @Test
    void falhaDoConsumidorMantemAFaturaEPermiteReenvio() {
        var cliente = clienteComLimite("1000");
        comprar(cliente, "123.45");
        invoiceClosedConsumer.failing(true);

        var fatura = closeInvoice.execute(cliente, corteAgora());

        await().atMost(ESPERA).untilAsserted(() -> assertThat(publicacao().get("status")).isEqualTo("FAILED"));
        assertThat(faturas(cliente)).isEqualTo(1);

        invoiceClosedConsumer.failing(false);
        failedPublications.resubmit(ResubmissionOptions.defaults());

        // O reenvio desserializa o evento do registro: Money e instantes precisam voltar iguais.
        await().atMost(ESPERA).until(() -> invoiceClosedConsumer.received().size() == 1);
        assertThat(invoiceClosedConsumer.received().getFirst()).isEqualTo(new InvoiceClosed(
                fatura.id().value(), cliente, fatura.cycleEnd(), brl("123.45"), 1, fatura.closedAt()));
        await().atMost(ESPERA).untilAsserted(() -> assertThat(publicacao().get("status")).isEqualTo("COMPLETED"));
    }

    @Test
    void eventoNaoCarregaDadosPessoais() {
        var cliente = clienteComLimite("1000");

        closeInvoice.execute(cliente, corteAgora());

        await().atMost(ESPERA).until(() -> invoiceClosedConsumer.received().size() == 1);
        assertThat((String) publicacao().get("serialized_event"))
                .contains(cliente.toString())
                .doesNotContain("Cliente Teste", "@example.com");
    }

    private void assertSemEfeito(UUID cliente, String reservado) {
        assertThat(faturas(cliente)).isZero();
        assertThat(count("select count(*) from invoice_line")).isZero();
        assertThat(valor(cliente, "reserved_amount")).isEqualTo(new BigDecimal(reservado));
        assertThat(valor(cliente, "outstanding_balance")).isEqualTo(new BigDecimal("0.00"));
        assertThat(count("select count(*) from account_limit_reservation where billed_cycle_end is not null"))
                .isZero();
        assertThat(count("select count(*) from account where last_billed_cycle_end is not null")).isZero();
        assertThat(count("select count(*) from event_publication where " + DO_FECHAMENTO)).isZero();
    }
}
