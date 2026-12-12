package com.eriksonwilliam.revolvingcredit.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.eriksonwilliam.revolvingcredit.payment.application.PayInvoiceCommand;
import com.eriksonwilliam.revolvingcredit.payment.application.PayableInvoiceNotFoundException;
import com.eriksonwilliam.revolvingcredit.payment.application.PaymentKeyConflictException;
import com.eriksonwilliam.revolvingcredit.payment.domain.PayableInvoiceStatus;
import com.eriksonwilliam.revolvingcredit.payment.domain.PaymentExceedsInvoiceBalanceException;
import com.eriksonwilliam.revolvingcredit.shared.InvalidMoneyException;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/** Pagamento de fatura ponta a ponta contra PostgreSQL real. */
class PaymentIT extends PaymentIntegrationTest {

    @Autowired
    private TransactionTemplate transaction;

    private static Money brl(String valor) {
        return Money.of(new BigDecimal(valor), "BRL");
    }

    private void assertSemEfeito(UUID cliente, UUID fatura, String saldo) {
        assertThat(valor(cliente, "outstanding_balance")).isEqualTo(new BigDecimal(saldo));
        assertThat(pagoNaFatura(fatura)).isEqualTo(new BigDecimal("0.00"));
        assertThat(count("select count(*) from invoice_payment")).isZero();
        assertThat(count("select count(*) from account_payment")).isZero();
        assertThat(count("select count(*) from event_publication where " + DO_PAGAMENTO)).isZero();
    }

    @Test
    void pagamentoParcialSeguidoDoTotalLiberaOLimitePeloValorPago() {
        var cliente = clienteComLimite("1000");
        comprar(cliente, "400");
        var fatura = fecharEAguardarFaturaAPagar(cliente);
        assertThat(valor(cliente, "available")).isEqualTo(new BigDecimal("600.00"));

        var parcial = pagar(UUID.randomUUID(), fatura, "150");

        assertThat(parcial.status()).isEqualTo(PayableInvoiceStatus.PARTIALLY_PAID);
        assertThat(parcial.remaining()).isEqualTo(brl("250"));
        assertThat(valor(cliente, "outstanding_balance")).isEqualTo(new BigDecimal("250.00"));
        assertThat(valor(cliente, "available")).isEqualTo(new BigDecimal("750.00"));

        var total = pagar(UUID.randomUUID(), fatura, "250");

        assertThat(total.status()).isEqualTo(PayableInvoiceStatus.PAID);
        assertThat(total.remaining()).isEqualTo(brl("0"));
        assertThat(valor(cliente, "outstanding_balance")).isEqualTo(new BigDecimal("0.00"));
        assertThat(valor(cliente, "available")).isEqualTo(new BigDecimal("1000.00"));
        assertThat(pagoNaFatura(fatura)).isEqualTo(new BigDecimal("400.00"));
        assertThat(soma("select sum(amount) from account_payment")).isEqualTo(new BigDecimal("400.00"));

        await().atMost(ESPERA).until(() -> paymentAppliedConsumer.received().size() == 2);
        assertThat(paymentAppliedConsumer.received()).extracting(evento -> evento.fullyPaid())
                .containsExactlyInAnyOrder(false, true);
    }

    @Test
    void mesmaChaveComMesmosDadosNaoBaixaDuasVezes() {
        var cliente = clienteComLimite("1000");
        comprar(cliente, "400");
        var fatura = fecharEAguardarFaturaAPagar(cliente);
        var chave = UUID.randomUUID();
        var primeiro = pagar(chave, fatura, "150");

        var repetido = pagar(chave, fatura, "150.00");
        var deNovo = pagar(chave, fatura, "150");

        assertThat(repetido.paymentId()).isEqualTo(primeiro.paymentId()).isEqualTo(deNovo.paymentId());
        assertThat(repetido.replayed()).isTrue();
        assertThat(primeiro.replayed()).isFalse();
        assertThat(valor(cliente, "outstanding_balance")).isEqualTo(new BigDecimal("250.00"));
        assertThat(pagoNaFatura(fatura)).isEqualTo(new BigDecimal("150.00"));
        assertThat(count("select count(*) from account_payment")).isEqualTo(1);
        assertThat(count("select count(*) from invoice_payment")).isEqualTo(1);
        await().atMost(ESPERA).until(() -> paymentAppliedConsumer.received().size() == 1);
        assertThat(count("select count(*) from event_publication where " + DO_PAGAMENTO)).isEqualTo(1);
    }

    @Test
    void mesmaChaveComOutrosDadosEhRecusadaSemEfeito() {
        var cliente = clienteComLimite("1000");
        comprar(cliente, "400");
        var fatura = fecharEAguardarFaturaAPagar(cliente);
        var chave = UUID.randomUUID();
        pagar(chave, fatura, "150");

        assertThatThrownBy(() -> pagar(chave, fatura, "100")).isInstanceOf(PaymentKeyConflictException.class);
        assertThatThrownBy(() -> pagar(chave, UUID.randomUUID(), "150"))
                .isInstanceOf(PaymentKeyConflictException.class);

        assertThat(valor(cliente, "outstanding_balance")).isEqualTo(new BigDecimal("250.00"));
        assertThat(count("select count(*) from account_payment")).isEqualTo(1);
    }

    @Test
    void pagamentoAcimaDoSaldoDaFaturaEhRecusadoSemEfeito() {
        var cliente = clienteComLimite("1000");
        comprar(cliente, "400");
        var fatura = fecharEAguardarFaturaAPagar(cliente);

        assertThatThrownBy(() -> pagar(UUID.randomUUID(), fatura, "400.01"))
                .isInstanceOf(PaymentExceedsInvoiceBalanceException.class);

        assertSemEfeito(cliente, fatura, "400.00");
    }

    @Test
    void faturaQuitadaNaoAceitaNovoPagamento() {
        var cliente = clienteComLimite("1000");
        comprar(cliente, "400");
        var fatura = fecharEAguardarFaturaAPagar(cliente);
        pagar(UUID.randomUUID(), fatura, "400");

        assertThatThrownBy(() -> pagar(UUID.randomUUID(), fatura, "0.01"))
                .isInstanceOf(PaymentExceedsInvoiceBalanceException.class);

        assertThat(valor(cliente, "outstanding_balance")).isEqualTo(new BigDecimal("0.00"));
        assertThat(count("select count(*) from invoice_payment")).isEqualTo(1);
    }

    @Test
    void faturaInexistenteEhRecusadaSemEfeito() {
        assertThatThrownBy(() -> pagar(UUID.randomUUID(), UUID.randomUUID(), "1"))
                .isInstanceOf(PayableInvoiceNotFoundException.class);

        assertThat(count("select count(*) from invoice_payment")).isZero();
    }

    @Test
    void valorComMaisDeDuasCasasOuForaDoTetoEhRecusadoSemEfeito() {
        var cliente = clienteComLimite("1000");
        comprar(cliente, "400");
        var fatura = fecharEAguardarFaturaAPagar(cliente);

        for (var valor : new String[] {"10.005", "100000000000000000"}) {
            assertThatThrownBy(() -> pagar(UUID.randomUUID(), fatura, valor))
                    .isInstanceOf(InvalidMoneyException.class);
        }

        assertSemEfeito(cliente, fatura, "400.00");
    }

    @Test
    void pagamentoEPublicacaoSaoGravadosNaMesmaTransacao() {
        var cliente = clienteComLimite("1000");
        comprar(cliente, "400");
        var fatura = fecharEAguardarFaturaAPagar(cliente);
        long[] publicacoesAntesDoRollback = new long[1];

        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            payInvoice.execute(new PayInvoiceCommand(UUID.randomUUID(), fatura, new BigDecimal("150"), "BRL"));
            publicacoesAntesDoRollback[0] = count("select count(*) from event_publication where " + DO_PAGAMENTO);
            throw new IllegalStateException("falha simulada na transação");
        })).hasMessage("falha simulada na transação");

        assertThat(publicacoesAntesDoRollback[0]).isEqualTo(1);
        assertSemEfeito(cliente, fatura, "400.00");
    }
}
