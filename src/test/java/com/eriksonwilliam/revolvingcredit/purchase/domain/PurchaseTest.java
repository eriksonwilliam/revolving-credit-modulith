package com.eriksonwilliam.revolvingcredit.purchase.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PurchaseTest {

    private static final PurchaseId ID = new PurchaseId(new UUID(0, 1));
    private static final UUID CLIENTE = new UUID(0, 99);
    private static final Instant AGORA = Instant.parse("2026-03-01T09:30:00Z");
    private static final Money VALOR = Money.of(new BigDecimal("400"), "BRL");

    private static InvalidPurchaseDataException invalido(Runnable acao) {
        try {
            acao.run();
        } catch (InvalidPurchaseDataException esperado) {
            return esperado;
        }
        throw new AssertionError("esperava InvalidPurchaseDataException");
    }

    @Test
    void autorizaCompra() {
        var compra = Purchase.authorize(ID, CLIENTE, VALOR, AGORA);

        assertThat(compra.id()).isEqualTo(ID);
        assertThat(compra.customerId()).isEqualTo(CLIENTE);
        assertThat(compra.amount()).isEqualTo(VALOR);
        assertThat(compra.status()).isEqualTo(PurchaseStatus.AUTHORIZED);
        assertThat(compra.authorizedAt()).isEqualTo(AGORA);
    }

    @Test
    void valorPrecisaSerMaiorQueZero() {
        assertThat(invalido(() -> Purchase.authorize(ID, CLIENTE, Money.of(BigDecimal.ZERO, "BRL"), AGORA)).field())
                .isEqualTo("amount");
        assertThat(invalido(() -> Purchase.authorize(ID, CLIENTE, Money.of(new BigDecimal("-1"), "BRL"), AGORA))
                .field()).isEqualTo("amount");
    }

    @Test
    void exigeDadosObrigatorios() {
        assertThatThrownBy(() -> Purchase.authorize(null, CLIENTE, VALOR, AGORA)).hasMessage("id");
        assertThat(invalido(() -> Purchase.authorize(ID, null, VALOR, AGORA)).field()).isEqualTo("customerId");
        assertThatThrownBy(() -> Purchase.authorize(ID, CLIENTE, null, AGORA)).hasMessage("amount");
        assertThatThrownBy(() -> Purchase.authorize(ID, CLIENTE, VALOR, null)).hasMessage("authorizedAt");
        assertThatThrownBy(() -> Purchase.restore(ID, CLIENTE, VALOR, null, AGORA)).hasMessage("status");
        assertThat(invalido(() -> new PurchaseId(null)).field()).isEqualTo("id");
    }

    @Test
    void restauraCompra() {
        var compra = Purchase.restore(ID, CLIENTE, VALOR, PurchaseStatus.AUTHORIZED, AGORA);

        assertThat(compra.status()).isEqualTo(PurchaseStatus.AUTHORIZED);
    }

    @Test
    void igualdadePeloIdentificador() {
        var compra = Purchase.authorize(ID, CLIENTE, VALOR, AGORA);
        var mesma = Purchase.authorize(ID, new UUID(0, 2), Money.of(BigDecimal.ONE, "USD"), AGORA);
        var outra = Purchase.authorize(new PurchaseId(new UUID(0, 3)), CLIENTE, VALOR, AGORA);

        assertThat(compra).isEqualTo(mesma).hasSameHashCodeAs(mesma);
        assertThat(compra).isNotEqualTo(outra).isNotEqualTo("outra coisa");
        assertThat(compra).hasToString("Purchase[id=%s, status=AUTHORIZED]".formatted(ID.value()));
    }
}
