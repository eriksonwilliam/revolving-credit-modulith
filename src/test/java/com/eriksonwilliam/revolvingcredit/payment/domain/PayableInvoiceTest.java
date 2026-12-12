package com.eriksonwilliam.revolvingcredit.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PayableInvoiceTest {

    private static final UUID FATURA = new UUID(0, 1);
    private static final UUID CLIENTE = new UUID(0, 2);
    private static final Instant CORTE = Instant.parse("2026-03-01T00:00:00Z");

    private static Money brl(String valor) {
        return Money.of(new BigDecimal(valor), "BRL");
    }

    private static PayableInvoice fatura(UUID id, UUID cliente, Money valor, int compras) {
        return new PayableInvoice(id, cliente, CORTE, valor, compras, CORTE, CORTE);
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
    void aceitaValorZeroDeFaturaVazia() {
        assertThat(fatura(FATURA, CLIENTE, brl("0"), 0).amountDue()).isEqualTo(brl("0.00"));
    }

    @Test
    void rejeitaValorNegativoEQuantidadeNegativa() {
        assertThat(invalido(() -> fatura(FATURA, CLIENTE, brl("-0.01"), 1)).field()).isEqualTo("amountDue");
        assertThat(invalido(() -> fatura(FATURA, CLIENTE, brl("1"), -1)).field()).isEqualTo("purchaseCount");
    }

    @Test
    void exigeIdentificadoresEInstantes() {
        assertThat(invalido(() -> fatura(null, CLIENTE, brl("1"), 1)).field()).isEqualTo("invoiceId");
        assertThat(invalido(() -> fatura(FATURA, null, brl("1"), 1)).field()).isEqualTo("customerId");
        assertThatThrownBy(() -> fatura(FATURA, CLIENTE, null, 1)).hasMessage("amountDue");
        assertThatThrownBy(() -> new PayableInvoice(FATURA, CLIENTE, null, brl("1"), 1, CORTE, CORTE))
                .hasMessage("cycleEnd");
        assertThatThrownBy(() -> new PayableInvoice(FATURA, CLIENTE, CORTE, brl("1"), 1, null, CORTE))
                .hasMessage("closedAt");
        assertThatThrownBy(() -> new PayableInvoice(FATURA, CLIENTE, CORTE, brl("1"), 1, CORTE, null))
                .hasMessage("registeredAt");
    }
}
