package com.eriksonwilliam.revolvingcredit.payment.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.account.AccountPayments;
import com.eriksonwilliam.revolvingcredit.account.BalancePayment;
import com.eriksonwilliam.revolvingcredit.payment.PaymentApplied;
import com.eriksonwilliam.revolvingcredit.payment.domain.InvalidPayableInvoiceException;
import com.eriksonwilliam.revolvingcredit.payment.domain.PayableInvoice;
import com.eriksonwilliam.revolvingcredit.payment.domain.PayableInvoiceStatus;
import com.eriksonwilliam.revolvingcredit.payment.domain.PaymentExceedsInvoiceBalanceException;
import com.eriksonwilliam.revolvingcredit.shared.InvalidMoneyException;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class PayInvoiceTest {

    private static final Instant AGORA = Instant.parse("2026-03-01T00:10:00Z");
    private static final Instant CORTE = Instant.parse("2026-03-01T00:00:00Z");
    private static final UUID FATURA = new UUID(0, 1);
    private static final UUID CLIENTE = new UUID(0, 2);

    private final InMemoryPaymentRepositories repositorios = new InMemoryPaymentRepositories();
    private final List<BalancePayment> baixas = new ArrayList<>();
    private final List<Object> publicados = new ArrayList<>();
    private final AtomicInteger sequencia = new AtomicInteger();
    private final AccountPayments conta = baixas::add;
    private final PayInvoice payInvoice = new PayInvoice(repositorios, repositorios,
            () -> new UUID(1, sequencia.incrementAndGet()), conta, publicados::add,
            Clock.fixed(AGORA, ZoneOffset.UTC));

    private static Money brl(String valor) {
        return Money.of(new BigDecimal(valor), "BRL");
    }

    private static PayInvoiceCommand pagar(UUID chave, String valor) {
        return new PayInvoiceCommand(chave, FATURA, new BigDecimal(valor), "BRL");
    }

    private void faturaDe(String devido) {
        repositorios.addIfAbsent(PayableInvoice.register(FATURA, CLIENTE, CORTE, brl(devido), 2, CORTE, CORTE));
    }

    @Test
    void parcialSeguidoDoTotalBaixaNaContaEPublicaCadaPagamento() {
        faturaDe("400");

        var parcial = payInvoice.execute(pagar(new UUID(0, 11), "150"));
        var total = payInvoice.execute(pagar(new UUID(0, 12), "250"));

        assertThat(parcial).isEqualTo(new PaymentResult(new UUID(1, 1), FATURA, brl("150"), AGORA, brl("250"),
                PayableInvoiceStatus.PARTIALLY_PAID, false));
        assertThat(total.remaining()).isEqualTo(brl("0"));
        assertThat(total.status()).isEqualTo(PayableInvoiceStatus.PAID);
        assertThat(baixas).containsExactly(
                new BalancePayment(new UUID(1, 1), CLIENTE, brl("150")),
                new BalancePayment(new UUID(1, 2), CLIENTE, brl("250")));
        assertThat(publicados).containsExactly(
                new PaymentApplied(new UUID(1, 1), FATURA, CLIENTE, brl("150"), brl("250"), false, AGORA),
                new PaymentApplied(new UUID(1, 2), FATURA, CLIENTE, brl("250"), brl("0"), true, AGORA));
    }

    @Test
    void mesmaChaveComMesmosDadosNaoBaixaDuasVezes() {
        faturaDe("400");
        var chave = new UUID(0, 11);
        var primeiro = payInvoice.execute(pagar(chave, "150"));

        var repetido = payInvoice.execute(pagar(chave, "150.00"));

        assertThat(repetido.paymentId()).isEqualTo(primeiro.paymentId());
        assertThat(repetido.amount()).isEqualTo(primeiro.amount());
        assertThat(repetido.remaining()).isEqualTo(brl("250"));
        assertThat(repetido.replayed()).isTrue();
        assertThat(baixas).hasSize(1);
        assertThat(publicados).hasSize(1);
        assertThat(repositorios.invoices.get(FATURA).amountPaid()).isEqualTo(brl("150"));
    }

    @Test
    void mesmaChaveComOutrosDadosEhRecusadaSemEfeito() {
        faturaDe("400");
        var chave = new UUID(0, 11);
        payInvoice.execute(pagar(chave, "150"));

        assertThatThrownBy(() -> payInvoice.execute(pagar(chave, "151")))
                .isInstanceOf(PaymentKeyConflictException.class)
                .hasMessageContaining(chave.toString());
        assertThatThrownBy(() -> payInvoice.execute(new PayInvoiceCommand(chave, new UUID(0, 9),
                new BigDecimal("150"), "BRL"))).isInstanceOf(PaymentKeyConflictException.class);
        assertThatThrownBy(() -> payInvoice.execute(new PayInvoiceCommand(chave, FATURA,
                new BigDecimal("150"), "USD"))).isInstanceOf(PaymentKeyConflictException.class);

        assertThat(baixas).hasSize(1);
        assertThat(publicados).hasSize(1);
    }

    @Test
    void pagamentoAcimaDoSaldoDaFaturaNaoBaixaNemPublica() {
        faturaDe("400");

        assertThatThrownBy(() -> payInvoice.execute(pagar(new UUID(0, 11), "400.01")))
                .isInstanceOf(PaymentExceedsInvoiceBalanceException.class);

        assertThat(baixas).isEmpty();
        assertThat(publicados).isEmpty();
    }

    @Test
    void faturaInexistenteEhRecusada() {
        assertThatThrownBy(() -> payInvoice.execute(pagar(new UUID(0, 11), "1")))
                .isInstanceOf(PayableInvoiceNotFoundException.class)
                .hasMessageContaining(FATURA.toString());
        assertThat(baixas).isEmpty();
    }

    @Test
    void valorInvalidoEhRecusadoAntesDeUsarAChave() {
        faturaDe("400");

        for (var valor : new String[] {"10.005", "100000000000000000"}) {
            assertThatThrownBy(() -> payInvoice.execute(pagar(new UUID(0, 11), valor)))
                    .isInstanceOf(InvalidMoneyException.class);
        }
        assertThatThrownBy(() -> payInvoice.execute(pagar(new UUID(0, 11), "0")))
                .isInstanceOf(InvalidPayableInvoiceException.class);
        assertThatThrownBy(() -> payInvoice.execute(new PayInvoiceCommand(null, FATURA, BigDecimal.ONE, "BRL")))
                .hasMessage("idempotencyKey");
        assertThatThrownBy(() -> payInvoice.execute(new PayInvoiceCommand(new UUID(0, 11), null, BigDecimal.ONE,
                "BRL"))).hasMessage("invoiceId");

        assertThat(repositorios.paymentsByKey).isEmpty();
        assertThat(baixas).isEmpty();
    }

    @Test
    void eventoExigeCamposEUsaAVersaoAtual() {
        var evento = new PaymentApplied(new UUID(0, 1), FATURA, CLIENTE, brl("1"), brl("0"), true, AGORA);
        assertThat(evento.version()).isEqualTo(PaymentApplied.CURRENT_VERSION).isEqualTo(1);
        assertThatThrownBy(() -> new PaymentApplied(null, FATURA, CLIENTE, brl("1"), brl("0"), true, AGORA))
                .hasMessage("paymentId");
        assertThatThrownBy(() -> new PaymentApplied(new UUID(0, 1), null, CLIENTE, brl("1"), brl("0"), true, AGORA))
                .hasMessage("invoiceId");
        assertThatThrownBy(() -> new PaymentApplied(new UUID(0, 1), FATURA, null, brl("1"), brl("0"), true, AGORA))
                .hasMessage("customerId");
        assertThatThrownBy(() -> new PaymentApplied(new UUID(0, 1), FATURA, CLIENTE, null, brl("0"), true, AGORA))
                .hasMessage("amount");
        assertThatThrownBy(() -> new PaymentApplied(new UUID(0, 1), FATURA, CLIENTE, brl("1"), null, true, AGORA))
                .hasMessage("remaining");
        assertThatThrownBy(() -> new PaymentApplied(new UUID(0, 1), FATURA, CLIENTE, brl("1"), brl("0"), true, null))
                .hasMessage("occurredAt");
    }
}
