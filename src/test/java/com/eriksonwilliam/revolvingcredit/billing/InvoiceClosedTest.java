package com.eriksonwilliam.revolvingcredit.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class InvoiceClosedTest {

    private static final UUID FATURA = new UUID(0, 1);
    private static final UUID CLIENTE = new UUID(0, 2);
    private static final Instant CORTE = Instant.parse("2026-03-01T00:00:00Z");
    private static final Money TOTAL = Money.of(new BigDecimal("10"), "BRL");

    @Test
    void construtorCurtoUsaAVersaoAtual() {
        var evento = new InvoiceClosed(FATURA, CLIENTE, CORTE, TOTAL, 2, CORTE);

        assertThat(evento.version()).isEqualTo(InvoiceClosed.CURRENT_VERSION).isEqualTo(1);
        assertThat(evento.purchaseCount()).isEqualTo(2);
    }

    @Test
    void exigeIdentificadoresValoresEInstantes() {
        assertThatThrownBy(() -> new InvoiceClosed(null, CLIENTE, CORTE, TOTAL, 0, CORTE)).hasMessage("invoiceId");
        assertThatThrownBy(() -> new InvoiceClosed(FATURA, null, CORTE, TOTAL, 0, CORTE)).hasMessage("customerId");
        assertThatThrownBy(() -> new InvoiceClosed(FATURA, CLIENTE, null, TOTAL, 0, CORTE)).hasMessage("cycleEnd");
        assertThatThrownBy(() -> new InvoiceClosed(FATURA, CLIENTE, CORTE, null, 0, CORTE)).hasMessage("total");
        assertThatThrownBy(() -> new InvoiceClosed(FATURA, CLIENTE, CORTE, TOTAL, 0, null)).hasMessage("occurredAt");
    }
}
