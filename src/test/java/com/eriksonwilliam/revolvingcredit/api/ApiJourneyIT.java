package com.eriksonwilliam.revolvingcredit.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Cenário ponta a ponta, só por HTTP: cadastro, limite, compra, fechamento e pagamentos. */
class ApiJourneyIT extends ApiIntegrationTest {

    private long notificacoes(UUID cliente, String tipo) {
        return jdbc.sql("select count(*) from notification where customer_id = :cliente and kind = :tipo")
                .param("cliente", cliente).param("tipo", tipo).query(Long.class).single();
    }

    @Test
    void jornadaCompletaPorHttp() {
        var cliente = cadastrar();
        var aprovacao = aguardar(200, () -> aprovar(cliente, "1000.00"));
        assertThat(aprovacao.json().get("customerId").asString()).isEqualTo(cliente.toString());

        var compra = aguardar(201, () -> comprar(cliente, "400.00", "BRL"));
        assertThat(compra.json().get("purchaseId").asString()).isNotBlank();

        var depoisDaCompra = get("/accounts/" + cliente);
        assertThat(decimal(depoisDaCompra, "totalLimit")).isEqualByComparingTo("1000.00");
        assertThat(decimal(depoisDaCompra, "reserved")).isEqualByComparingTo("400.00");
        assertThat(decimal(depoisDaCompra, "outstandingBalance")).isEqualByComparingTo("0");
        assertThat(decimal(depoisDaCompra, "available")).isEqualByComparingTo("600.00");
        assertThat(depoisDaCompra.json().get("currency").asString()).isEqualTo("BRL");

        var fatura = faturaAPagar(cliente);
        var depoisDoFechamento = get("/accounts/" + cliente);
        assertThat(decimal(depoisDoFechamento, "reserved")).isEqualByComparingTo("0");
        assertThat(decimal(depoisDoFechamento, "outstandingBalance")).isEqualByComparingTo("400.00");
        assertThat(decimal(depoisDoFechamento, "available")).isEqualByComparingTo("600.00");
        var aberta = get("/payable-invoices/" + fatura);
        assertThat(aberta.json().get("status").asString()).isEqualTo("OPEN");
        assertThat(decimal(aberta, "amountDue")).isEqualByComparingTo("400.00");

        var chaveParcial = UUID.randomUUID();
        var parcial = pagar(chaveParcial, fatura, "150.00", "BRL");
        assertThat(parcial.status()).isEqualTo(201);
        assertThat(parcial.json().get("status").asString()).isEqualTo("PARTIALLY_PAID");
        assertThat(decimal(parcial, "remaining")).isEqualByComparingTo("250.00");
        assertThat(parcial.json().get("replayed").asBoolean()).isFalse();
        assertThat(decimal(get("/accounts/" + cliente), "available")).isEqualByComparingTo("750.00");

        var repetido = pagar(chaveParcial, fatura, "150.00", "BRL");
        assertThat(repetido.status()).isEqualTo(200);
        assertThat(repetido.json().get("replayed").asBoolean()).isTrue();
        assertThat(repetido.json().get("paymentId")).isEqualTo(parcial.json().get("paymentId"));
        var depoisDaRepeticao = get("/accounts/" + cliente);
        assertThat(decimal(depoisDaRepeticao, "outstandingBalance")).isEqualByComparingTo("250.00");
        assertThat(decimal(depoisDaRepeticao, "available")).isEqualByComparingTo("750.00");

        var total = pagar(UUID.randomUUID(), fatura, "250.00", "BRL");
        assertThat(total.status()).isEqualTo(201);
        assertThat(total.json().get("status").asString()).isEqualTo("PAID");
        assertThat(decimal(total, "remaining")).isEqualByComparingTo(BigDecimal.ZERO);

        var quitada = get("/accounts/" + cliente);
        assertThat(decimal(quitada, "outstandingBalance")).isEqualByComparingTo("0");
        assertThat(decimal(quitada, "available")).isEqualByComparingTo("1000.00");
        var faturaQuitada = get("/payable-invoices/" + fatura);
        assertThat(faturaQuitada.json().get("status").asString()).isEqualTo("PAID");
        assertThat(decimal(faturaQuitada, "amountPaid")).isEqualByComparingTo("400.00");

        // A repetição não publica de novo: duas notificações de pagamento, não três.
        await().atMost(ESPERA).until(() -> notificacoes(cliente, "PAYMENT_APPLIED") == 2);
        assertThat(notificacoes(cliente, "CREDIT_LIMIT_APPROVED")).isEqualTo(1);
        assertThat(notificacoes(cliente, "INVOICE_CLOSED")).isEqualTo(1);
    }

    @Test
    void fechamentoRepetidoDoMesmoCicloDevolveAMesmaFatura() {
        var cliente = clienteComConta("500.00");
        aguardar(201, () -> comprar(cliente, "100.00", "BRL"));
        var corte = corteAgora();

        var primeiro = fechar(cliente, corte);
        var segundo = fechar(cliente, corte);

        assertThat(segundo.status()).isEqualTo(200);
        assertThat(segundo.json().get("invoiceId")).isEqualTo(primeiro.json().get("invoiceId"));
        assertThat(decimal(get("/accounts/" + cliente), "outstandingBalance")).isEqualByComparingTo("100.00");
    }
}
