package com.eriksonwilliam.revolvingcredit.billing.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.billing.InvoiceClosed;
import com.eriksonwilliam.revolvingcredit.shared.CurrencyMismatchException;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class InvoiceTest {

    private static final InvoiceId ID = new InvoiceId(new UUID(0, 1));
    private static final UUID CLIENTE = new UUID(0, 99);
    private static final Currency BRL = Currency.getInstance("BRL");
    private static final Instant CORTE = Instant.parse("2026-03-01T00:00:00Z");
    private static final Instant FECHAMENTO = CORTE.plusSeconds(30);

    private static Money brl(String valor) {
        return Money.of(new BigDecimal(valor), "BRL");
    }

    private static InvoiceLine compra(long id, String valor, Instant quando) {
        return new InvoiceLine(new UUID(0, id), brl(valor), quando);
    }

    private static InvalidInvoiceDataException invalido(Runnable acao) {
        try {
            acao.run();
        } catch (InvalidInvoiceDataException esperado) {
            return esperado;
        }
        throw new AssertionError("esperava InvalidInvoiceDataException");
    }

    @Test
    void fechamentoSomaAsComprasDoCicloERegistraOEvento() {
        var compras = List.of(
                compra(11, "100", CORTE.minusSeconds(3)),
                compra(12, "250.50", CORTE.minusSeconds(2)),
                compra(13, "49.50", CORTE.minusNanos(1_000)));

        var fatura = Invoice.close(ID, CLIENTE, CORTE, BRL, compras, FECHAMENTO);

        assertThat(fatura.total()).isEqualTo(brl("400.00"));
        assertThat(fatura.purchaseCount()).isEqualTo(3);
        assertThat(fatura.lines()).isEqualTo(compras);
        assertThat(fatura.id()).isEqualTo(ID);
        assertThat(fatura.customerId()).isEqualTo(CLIENTE);
        assertThat(fatura.cycleEnd()).isEqualTo(CORTE);
        assertThat(fatura.closedAt()).isEqualTo(FECHAMENTO);
        assertThat(fatura.pullDomainEvents()).containsExactly(
                new InvoiceClosed(ID.value(), CLIENTE, CORTE, brl("400.00"), 3, FECHAMENTO));
        assertThat(fatura.pullDomainEvents()).isEmpty();
    }

    @Test
    void faturaVaziaFechaComZeroNaMoedaDaContaEPublicaOEvento() {
        var fatura = Invoice.close(ID, CLIENTE, CORTE, BRL, List.of(), FECHAMENTO);

        assertThat(fatura.total()).isEqualTo(brl("0.00"));
        assertThat(fatura.purchaseCount()).isZero();
        assertThat(fatura.pullDomainEvents()).containsExactly(
                new InvoiceClosed(ID.value(), CLIENTE, CORTE, brl("0.00"), 0, FECHAMENTO));
    }

    @Test
    void corteNoProprioInstanteDoFechamentoEhAceito() {
        assertThat(Invoice.close(ID, CLIENTE, CORTE, BRL, List.of(), CORTE).closedAt()).isEqualTo(CORTE);
    }

    @Test
    void restauracaoNaoRegistraEvento() {
        var fatura = Invoice.restore(ID, CLIENTE, CORTE, BRL, List.of(compra(11, "10", CORTE.minusSeconds(1))),
                FECHAMENTO);

        assertThat(fatura.total()).isEqualTo(brl("10"));
        assertThat(fatura.pullDomainEvents()).isEmpty();
    }

    @Test
    void comprasSaoCopiadas() {
        var compras = new ArrayList<InvoiceLine>();
        compras.add(compra(11, "10", CORTE.minusSeconds(1)));
        var fatura = Invoice.close(ID, CLIENTE, CORTE, BRL, compras, FECHAMENTO);

        compras.add(compra(12, "20", CORTE.minusSeconds(1)));

        assertThat(fatura.lines()).hasSize(1);
        assertThatThrownBy(() -> fatura.lines().add(compra(13, "1", CORTE))).isInstanceOf(
                UnsupportedOperationException.class);
    }

    @Test
    void corteNoFuturoDoFechamentoEhInvalido() {
        assertThat(invalido(() -> Invoice.close(ID, CLIENTE, FECHAMENTO.plusNanos(1_000), BRL, List.of(),
                FECHAMENTO)).field()).isEqualTo("cycleEnd");
    }

    @Test
    void compraNoCorteOuDepoisNaoEntraNaFatura() {
        assertThat(invalido(() -> Invoice.close(ID, CLIENTE, CORTE, BRL, List.of(compra(11, "1", CORTE)),
                FECHAMENTO)).getMessage()).contains("não é anterior ao corte");
        assertThat(invalido(() -> Invoice.close(ID, CLIENTE, CORTE, BRL,
                List.of(compra(11, "1", CORTE.plusSeconds(1))), FECHAMENTO)).field()).isEqualTo("lines");
    }

    @Test
    void mesmaCompraDuasVezesEhInvalida() {
        var compra = compra(11, "1", CORTE.minusSeconds(1));

        assertThat(invalido(() -> Invoice.close(ID, CLIENTE, CORTE, BRL, List.of(compra, compra), FECHAMENTO))
                .getMessage()).contains("compra repetida");
    }

    @Test
    void compraEmOutraMoedaEhRecusada() {
        var emDolar = new InvoiceLine(new UUID(0, 11), Money.of(BigDecimal.ONE, "USD"), CORTE.minusSeconds(1));

        assertThatThrownBy(() -> Invoice.close(ID, CLIENTE, CORTE, BRL, List.of(emDolar), FECHAMENTO))
                .isInstanceOf(CurrencyMismatchException.class);
    }

    @Test
    void compraExigeValorPositivoECamposObrigatorios() {
        assertThat(invalido(() -> compra(11, "0", CORTE)).field()).isEqualTo("amount");
        assertThat(invalido(() -> compra(11, "-1", CORTE)).field()).isEqualTo("amount");
        assertThatThrownBy(() -> new InvoiceLine(null, brl("1"), CORTE)).hasMessage("purchaseId");
        assertThatThrownBy(() -> new InvoiceLine(new UUID(0, 1), null, CORTE)).hasMessage("amount");
        assertThatThrownBy(() -> new InvoiceLine(new UUID(0, 1), brl("1"), null)).hasMessage("purchasedAt");
    }

    @Test
    void faturaExigeCamposObrigatorios() {
        assertThat(invalido(() -> new InvoiceId(null)).field()).isEqualTo("id");
        assertThat(invalido(() -> Invoice.close(ID, null, CORTE, BRL, List.of(), FECHAMENTO)).field())
                .isEqualTo("customerId");
        assertThatThrownBy(() -> Invoice.restore(null, CLIENTE, CORTE, BRL, List.of(), FECHAMENTO)).hasMessage("id");
        assertThatThrownBy(() -> Invoice.close(ID, CLIENTE, null, BRL, List.of(), FECHAMENTO))
                .hasMessage("cycleEnd");
        assertThatThrownBy(() -> Invoice.close(ID, CLIENTE, CORTE, null, List.of(), FECHAMENTO))
                .hasMessage("currency");
        assertThatThrownBy(() -> Invoice.close(ID, CLIENTE, CORTE, BRL, null, FECHAMENTO)).hasMessage("lines");
        assertThatThrownBy(() -> Invoice.close(ID, CLIENTE, CORTE, BRL, List.of(), null)).hasMessage("closedAt");
    }

    @Test
    void igualdadePeloIdentificador() {
        var fatura = Invoice.close(ID, CLIENTE, CORTE, BRL, List.of(), FECHAMENTO);
        var mesma = Invoice.restore(ID, new UUID(0, 5), CORTE.minusSeconds(9), BRL, List.of(), FECHAMENTO);
        var outra = Invoice.close(new InvoiceId(new UUID(0, 2)), CLIENTE, CORTE, BRL, List.of(), FECHAMENTO);

        assertThat(fatura).isEqualTo(mesma).hasSameHashCodeAs(mesma);
        assertThat(fatura).isNotEqualTo(outra).isNotEqualTo("outra coisa");
        assertThat(fatura).hasToString("Invoice[id=%s]".formatted(ID.value()));
    }
}
