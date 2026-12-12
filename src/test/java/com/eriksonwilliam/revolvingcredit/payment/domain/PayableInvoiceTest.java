package com.eriksonwilliam.revolvingcredit.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.shared.CurrencyMismatchException;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PayableInvoiceTest {

    private static final UUID FATURA = new UUID(0, 1);
    private static final UUID CLIENTE = new UUID(0, 2);
    private static final UUID CHAVE = new UUID(0, 3);
    private static final UUID PAGAMENTO = new UUID(0, 4);
    private static final Instant CORTE = Instant.parse("2026-03-01T00:00:00Z");
    private static final Instant AGORA = CORTE.plusSeconds(60);

    private static Money brl(String valor) {
        return Money.of(new BigDecimal(valor), "BRL");
    }

    private static PayableInvoice fatura(String devido) {
        return PayableInvoice.register(FATURA, CLIENTE, CORTE, brl(devido), 3, CORTE, CORTE);
    }

    private static PayableInvoice restaurada(Money devido, Money pago) {
        return PayableInvoice.restore(FATURA, CLIENTE, CORTE, devido, 3, CORTE, CORTE, pago);
    }

    private static InvalidPayableInvoiceException invalido(Runnable acao) {
        try {
            acao.run();
        } catch (InvalidPayableInvoiceException esperado) {
            return esperado;
        }
        throw new AssertionError("esperava InvalidPayableInvoiceException");
    }

    @Test
    void registroComecaSemNadaPago() {
        var fatura = fatura("400");

        assertThat(fatura.invoiceId()).isEqualTo(FATURA);
        assertThat(fatura.customerId()).isEqualTo(CLIENTE);
        assertThat(fatura.cycleEnd()).isEqualTo(CORTE);
        assertThat(fatura.purchaseCount()).isEqualTo(3);
        assertThat(fatura.closedAt()).isEqualTo(CORTE);
        assertThat(fatura.registeredAt()).isEqualTo(CORTE);
        assertThat(fatura.amountDue()).isEqualTo(brl("400"));
        assertThat(fatura.amountPaid()).isEqualTo(brl("0"));
        assertThat(fatura.remaining()).isEqualTo(brl("400"));
        assertThat(fatura.status()).isEqualTo(PayableInvoiceStatus.OPEN);
    }

    @Test
    void faturaVaziaJaNasceQuitada() {
        assertThat(fatura("0").status()).isEqualTo(PayableInvoiceStatus.PAID);
    }

    @Test
    void pagamentoParcialSeguidoDoTotalQuitaAFatura() {
        var fatura = fatura("400");

        var parcial = fatura.pay(PAGAMENTO, CHAVE, brl("150"), AGORA);

        assertThat(parcial).isEqualTo(new InvoicePayment(PAGAMENTO, CHAVE, FATURA, brl("150"), AGORA));
        assertThat(fatura.remaining()).isEqualTo(brl("250"));
        assertThat(fatura.status()).isEqualTo(PayableInvoiceStatus.PARTIALLY_PAID);

        fatura.pay(new UUID(0, 5), new UUID(0, 6), brl("250"), AGORA);

        assertThat(fatura.remaining()).isEqualTo(brl("0"));
        assertThat(fatura.amountPaid()).isEqualTo(brl("400"));
        assertThat(fatura.status()).isEqualTo(PayableInvoiceStatus.PAID);
    }

    @Test
    void pagamentoAcimaDoSaldoEhRecusadoSemAlterarAFatura() {
        var fatura = fatura("400");
        fatura.pay(PAGAMENTO, CHAVE, brl("400"), AGORA);

        assertThatThrownBy(() -> fatura("400").pay(PAGAMENTO, CHAVE, brl("400.01"), AGORA))
                .isInstanceOf(PaymentExceedsInvoiceBalanceException.class)
                .hasMessageContaining(FATURA.toString());
        assertThatThrownBy(() -> fatura.pay(new UUID(0, 9), new UUID(0, 9), brl("0.01"), AGORA))
                .isInstanceOf(PaymentExceedsInvoiceBalanceException.class);
        assertThat(fatura.amountPaid()).isEqualTo(brl("400"));
    }

    @Test
    void pagamentoInvalidoEhRecusadoSemAlterarAFatura() {
        var fatura = fatura("400");

        assertThat(invalido(() -> fatura.pay(PAGAMENTO, CHAVE, brl("0"), AGORA)).field()).isEqualTo("amount");
        assertThat(invalido(() -> fatura.pay(PAGAMENTO, CHAVE, brl("-1"), AGORA)).field()).isEqualTo("amount");
        assertThatThrownBy(() -> fatura.pay(PAGAMENTO, CHAVE, Money.of(BigDecimal.ONE, "USD"), AGORA))
                .isInstanceOf(CurrencyMismatchException.class);
        assertThatThrownBy(() -> fatura.pay(PAGAMENTO, CHAVE, null, AGORA)).hasMessage("amount");
        assertThatThrownBy(() -> fatura.pay(null, CHAVE, brl("1"), AGORA)).hasMessage("id");
        assertThatThrownBy(() -> fatura.pay(PAGAMENTO, null, brl("1"), AGORA)).hasMessage("idempotencyKey");
        assertThatThrownBy(() -> fatura.pay(PAGAMENTO, CHAVE, brl("1"), null)).hasMessage("paidAt");
        assertThat(fatura.amountPaid()).isEqualTo(brl("0"));
    }

    @Test
    void mesmoPedidoEhMesmaFaturaEMesmoValorNaMesmaMoeda() {
        var pagamento = new InvoicePayment(PAGAMENTO, CHAVE, FATURA, brl("150"), AGORA);

        assertThat(pagamento.sameRequestAs(FATURA, brl("150.00"))).isTrue();
        assertThat(pagamento.sameRequestAs(FATURA, brl("150.01"))).isFalse();
        assertThat(pagamento.sameRequestAs(new UUID(0, 7), brl("150"))).isFalse();
        assertThat(pagamento.sameRequestAs(FATURA, Money.of(new BigDecimal("150"), "USD"))).isFalse();
        assertThatThrownBy(() -> new InvoicePayment(PAGAMENTO, CHAVE, null, brl("1"), AGORA)).hasMessage("invoiceId");
    }

    @Test
    void restauracaoRejeitaEstadoIncoerente() {
        assertThat(invalido(() -> restaurada(brl("400"), brl("-0.01"))).field()).isEqualTo("amountPaid");
        assertThat(invalido(() -> restaurada(brl("400"), brl("400.01"))).field()).isEqualTo("amountPaid");
        assertThatThrownBy(() -> restaurada(brl("400"), Money.of(BigDecimal.ONE, "USD")))
                .isInstanceOf(CurrencyMismatchException.class);
        assertThatThrownBy(() -> restaurada(brl("400"), null)).hasMessage("amountPaid");
        assertThat(restaurada(brl("400"), brl("400")).status()).isEqualTo(PayableInvoiceStatus.PAID);
    }

    @Test
    void rejeitaValorNegativoEQuantidadeNegativa() {
        assertThat(invalido(() -> PayableInvoice.register(FATURA, CLIENTE, CORTE, brl("-0.01"), 1, CORTE, CORTE))
                .field()).isEqualTo("amountDue");
        assertThat(invalido(() -> PayableInvoice.register(FATURA, CLIENTE, CORTE, brl("1"), -1, CORTE, CORTE))
                .field()).isEqualTo("purchaseCount");
    }

    @Test
    void exigeIdentificadoresEInstantes() {
        assertThat(invalido(() -> PayableInvoice.register(null, CLIENTE, CORTE, brl("1"), 1, CORTE, CORTE))
                .field()).isEqualTo("invoiceId");
        assertThat(invalido(() -> PayableInvoice.register(FATURA, null, CORTE, brl("1"), 1, CORTE, CORTE))
                .field()).isEqualTo("customerId");
        assertThatThrownBy(() -> PayableInvoice.register(FATURA, CLIENTE, CORTE, null, 1, CORTE, CORTE))
                .hasMessage("amountDue");
        assertThatThrownBy(() -> PayableInvoice.restore(FATURA, CLIENTE, CORTE, null, 1, CORTE, CORTE, brl("0")))
                .hasMessage("amountDue");
        assertThatThrownBy(() -> PayableInvoice.register(FATURA, CLIENTE, null, brl("1"), 1, CORTE, CORTE))
                .hasMessage("cycleEnd");
        assertThatThrownBy(() -> PayableInvoice.register(FATURA, CLIENTE, CORTE, brl("1"), 1, null, CORTE))
                .hasMessage("closedAt");
        assertThatThrownBy(() -> PayableInvoice.register(FATURA, CLIENTE, CORTE, brl("1"), 1, CORTE, null))
                .hasMessage("registeredAt");
    }

    @Test
    void igualdadePeloIdDaFatura() {
        var fatura = fatura("400");
        var mesma = restaurada(brl("10"), brl("5"));
        var outra = PayableInvoice.register(new UUID(0, 8), CLIENTE, CORTE, brl("400"), 3, CORTE, CORTE);

        assertThat(fatura).isEqualTo(mesma).hasSameHashCodeAs(mesma);
        assertThat(fatura).isNotEqualTo(outra).isNotEqualTo("outra coisa");
        assertThat(fatura).hasToString("PayableInvoice[invoiceId=%s]".formatted(FATURA));
    }

    /** Propriedade: em qualquer sequência de pagamentos aceitos, pago + saldo = devido e o saldo nunca fica negativo. */
    @Test
    void pagamentosSucessivosNuncaPassamDoDevido() {
        var aleatorio = new Random(20260402);
        for (int rodada = 0; rodada < 200; rodada++) {
            var devido = brl("%d.%02d".formatted(1 + aleatorio.nextInt(5000), aleatorio.nextInt(100)));
            var fatura = PayableInvoice.register(FATURA, CLIENTE, CORTE, devido, 1, CORTE, CORTE);
            var pago = brl("0");
            for (int passo = 0; passo < 20; passo++) {
                var tentativa = brl(devido.amount().multiply(new BigDecimal(aleatorio.nextInt(60) + 1))
                        .divide(new BigDecimal(100), 2, RoundingMode.DOWN).max(new BigDecimal("0.01"))
                        .toPlainString());
                if (tentativa.isGreaterThan(fatura.remaining())) {
                    assertThatThrownBy(() -> fatura.pay(UUID.randomUUID(), UUID.randomUUID(), tentativa, AGORA))
                            .isInstanceOf(PaymentExceedsInvoiceBalanceException.class);
                } else {
                    fatura.pay(UUID.randomUUID(), UUID.randomUUID(), tentativa, AGORA);
                    pago = pago.plus(tentativa);
                }
                assertThat(fatura.amountPaid()).isEqualTo(pago);
                assertThat(fatura.amountPaid().plus(fatura.remaining())).isEqualTo(devido);
                assertThat(fatura.remaining().isNegative()).isFalse();
            }
        }
    }
}
