package com.eriksonwilliam.revolvingcredit.payment.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.payment.application.RegisterPayableInvoice.Outcome;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RegisterPayableInvoiceTest {

    private static final Instant AGORA = Instant.parse("2026-03-01T00:01:00Z");
    private static final Instant CORTE = Instant.parse("2026-03-01T00:00:00Z");
    private static final UUID FATURA = new UUID(0, 1);
    private static final UUID CLIENTE = new UUID(0, 2);

    private final InMemoryPaymentRepositories repositorios = new InMemoryPaymentRepositories();
    private final RegisterPayableInvoice registrar = new RegisterPayableInvoice(repositorios, repositorios,
            Clock.fixed(AGORA, ZoneOffset.UTC));

    private static Money brl(String valor) {
        return Money.of(new BigDecimal(valor), "BRL");
    }

    private static RegisterPayableInvoiceCommand comando(String total, int versao) {
        return new RegisterPayableInvoiceCommand(FATURA, CLIENTE, CORTE, brl(total), 3, CORTE.plusSeconds(1), versao);
    }

    @Test
    void registraAFaturaAPagarComOTotalDoFechamento() {
        assertThat(registrar.execute(comando("400", 1))).isEqualTo(Outcome.REGISTERED);

        var registrada = repositorios.invoices.get(FATURA);
        assertThat(registrada.amountDue()).isEqualTo(brl("400"));
        assertThat(registrada.amountPaid()).isEqualTo(brl("0"));
        assertThat(registrada.customerId()).isEqualTo(CLIENTE);
        assertThat(registrada.closedAt()).isEqualTo(CORTE.plusSeconds(1));
        assertThat(registrada.registeredAt()).isEqualTo(AGORA);
        assertThat(repositorios.rejected).isEmpty();
    }

    @Test
    void reentregaNaoDuplicaNemAlteraOValor() {
        registrar.execute(comando("400", 1));

        assertThat(registrar.execute(comando("400", 1))).isEqualTo(Outcome.ALREADY_REGISTERED);
        assertThat(registrar.execute(comando("999", 1))).isEqualTo(Outcome.ALREADY_REGISTERED);

        assertThat(repositorios.invoices).hasSize(1);
        assertThat(repositorios.invoices.get(FATURA).amountDue()).isEqualTo(brl("400"));
    }

    @Test
    void versaoDesconhecidaEhRecusadaComRegistroAuditavelSemGravarAFatura() {
        assertThat(registrar.execute(comando("400", 2))).isEqualTo(Outcome.REJECTED);
        assertThat(registrar.execute(comando("400", 0))).isEqualTo(Outcome.REJECTED);

        assertThat(repositorios.invoices).isEmpty();
        assertThat(repositorios.rejected).hasSize(2).allSatisfy(recusa -> {
            assertThat(recusa.eventType()).isEqualTo("InvoiceClosed");
            assertThat(recusa.sourceId()).isEqualTo(FATURA);
            assertThat(recusa.rejectedAt()).isEqualTo(AGORA);
        });
        assertThat(repositorios.rejected.getFirst().reason()).contains("Versão de evento não suportada: 2");
        assertThat(RegisterPayableInvoice.SUPPORTED_EVENT_VERSION).isEqualTo(1);
    }

    @Test
    void totalNegativoEhRecusadoComRegistroAuditavelSemGravarAFatura() {
        assertThat(registrar.execute(comando("-1", 1))).isEqualTo(Outcome.REJECTED);

        assertThat(repositorios.invoices).isEmpty();
        assertThat(repositorios.rejected).singleElement()
                .satisfies(recusa -> assertThat(recusa.reason()).contains("amountDue"));
    }

    @Test
    void semIdDaFaturaNaoHaComoAuditarEFalha() {
        assertThatThrownBy(() -> registrar.execute(
                new RegisterPayableInvoiceCommand(null, CLIENTE, CORTE, brl("1"), 1, CORTE, 1)))
                .hasMessage("invoiceId");
        assertThat(repositorios.rejected).isEmpty();
    }
}
