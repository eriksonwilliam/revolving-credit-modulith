package com.eriksonwilliam.revolvingcredit.billing.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.account.AccountBilling;
import com.eriksonwilliam.revolvingcredit.account.AccountNotFoundException;
import com.eriksonwilliam.revolvingcredit.account.BilledCycle;
import com.eriksonwilliam.revolvingcredit.account.BilledReservation;
import com.eriksonwilliam.revolvingcredit.account.CycleAlreadyBilledException;
import com.eriksonwilliam.revolvingcredit.billing.InvoiceClosed;
import com.eriksonwilliam.revolvingcredit.billing.application.InvoiceClosingRefusedException.Reason;
import com.eriksonwilliam.revolvingcredit.billing.domain.InvoiceId;
import com.eriksonwilliam.revolvingcredit.billing.domain.InvoiceLine;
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

class CloseInvoiceTest {

    private static final Instant AGORA = Instant.parse("2026-03-01T00:00:30Z");
    private static final Instant CORTE = Instant.parse("2026-03-01T00:00:00Z");
    private static final UUID CLIENTE = new UUID(0, 99);

    private final InMemoryInvoiceRepository repository = new InMemoryInvoiceRepository();
    private final List<Object> publicados = new ArrayList<>();
    private final List<Instant> cortesFaturados = new ArrayList<>();
    private final AtomicInteger sequencia = new AtomicInteger();
    private RuntimeException recusaDaConta;
    private List<BilledReservation> reservasDoCiclo = List.of();

    private final AccountBilling conta = (cliente, corte) -> {
        if (recusaDaConta != null) {
            throw recusaDaConta;
        }
        cortesFaturados.add(corte);
        var total = reservasDoCiclo.stream().map(BilledReservation::amount).reduce(brl("0"), Money::plus);
        return new BilledCycle(cliente, corte, total, reservasDoCiclo);
    };

    private final CloseInvoice closeInvoice = new CloseInvoice(repository,
            () -> new InvoiceId(new UUID(0, sequencia.incrementAndGet())), conta, publicados::add,
            Clock.fixed(AGORA, ZoneOffset.UTC));

    private static Money brl(String valor) {
        return Money.of(new BigDecimal(valor), "BRL");
    }

    @Test
    void fechaComAsReservasDoCicloEPublicaInvoiceClosed() {
        var compra = new UUID(0, 11);
        reservasDoCiclo = List.of(new BilledReservation(compra, brl("150.25"), CORTE.minusSeconds(1)));

        var fatura = closeInvoice.execute(CLIENTE, CORTE);

        assertThat(fatura.id()).isEqualTo(new InvoiceId(new UUID(0, 1)));
        assertThat(fatura.total()).isEqualTo(brl("150.25"));
        assertThat(fatura.lines()).containsExactly(new InvoiceLine(compra, brl("150.25"), CORTE.minusSeconds(1)));
        assertThat(fatura.closedAt()).isEqualTo(AGORA);
        assertThat(repository.findByCycle(CLIENTE, CORTE)).contains(fatura);
        assertThat(publicados).containsExactly(
                new InvoiceClosed(new UUID(0, 1), CLIENTE, CORTE, brl("150.25"), 1, AGORA));
        assertThat(cortesFaturados).containsExactly(CORTE);
    }

    @Test
    void faturaVaziaFechaComZeroEPublica() {
        var fatura = closeInvoice.execute(CLIENTE, CORTE);

        assertThat(fatura.total()).isEqualTo(brl("0.00"));
        assertThat(publicados).hasSize(1);
    }

    @Test
    void fechamentoRepetidoDevolveAFaturaExistenteSemFaturarNemPublicarDeNovo() {
        var primeira = closeInvoice.execute(CLIENTE, CORTE);

        var segunda = closeInvoice.execute(CLIENTE, CORTE);

        assertThat(segunda).isEqualTo(primeira);
        assertThat(segunda.total()).isEqualTo(primeira.total());
        assertThat(cortesFaturados).containsExactly(CORTE);
        assertThat(publicados).hasSize(1);
    }

    @Test
    void closeDizSeAFaturaFoiFechadaAgoraOuDevolvidaPorIdempotencia() {
        var primeira = closeInvoice.close(CLIENTE, CORTE);
        var segunda = closeInvoice.close(CLIENTE, CORTE);

        assertThat(primeira.created()).isTrue();
        assertThat(segunda.created()).isFalse();
        assertThat(segunda.invoice()).isEqualTo(primeira.invoice());
        assertThat(publicados).hasSize(1);
    }

    @Test
    void corteNoFuturoEhRecusadoSemEfeito() {
        assertThatThrownBy(() -> closeInvoice.execute(CLIENTE, AGORA.plusNanos(1_000)))
                .isInstanceOfSatisfying(InvoiceClosingRefusedException.class,
                        erro -> assertThat(erro.reason()).isEqualTo(Reason.CYCLE_END_IN_FUTURE))
                .hasMessageContaining("CYCLE_END_IN_FUTURE");

        assertThat(repository.claimed).isEmpty();
        assertThat(cortesFaturados).isEmpty();
        assertThat(publicados).isEmpty();
    }

    @Test
    void corteIgualAoInstanteDoFechamentoEhAceito() {
        assertThat(closeInvoice.execute(CLIENTE, AGORA).cycleEnd()).isEqualTo(AGORA);
    }

    @Test
    void recusasDaContaViramErroDoBillingSemPublicar() {
        recusaDaConta = new AccountNotFoundException(CLIENTE);
        assertThatThrownBy(() -> closeInvoice.execute(CLIENTE, CORTE))
                .isInstanceOfSatisfying(InvoiceClosingRefusedException.class,
                        erro -> assertThat(erro.reason()).isEqualTo(Reason.ACCOUNT_NOT_FOUND))
                .hasCause(recusaDaConta);

        recusaDaConta = new CycleAlreadyBilledException(CLIENTE, CORTE.minusSeconds(1), CORTE);
        assertThatThrownBy(() -> closeInvoice.execute(CLIENTE, CORTE.minusSeconds(1)))
                .isInstanceOfSatisfying(InvoiceClosingRefusedException.class,
                        erro -> assertThat(erro.reason()).isEqualTo(Reason.CYCLE_END_NOT_AFTER_LAST_CLOSED))
                .hasCause(recusaDaConta);

        assertThat(repository.completed).isEmpty();
        assertThat(publicados).isEmpty();
    }

    @Test
    void exigeClienteECorte() {
        assertThatThrownBy(() -> closeInvoice.execute(null, CORTE)).hasMessage("customerId");
        assertThatThrownBy(() -> closeInvoice.execute(CLIENTE, null)).hasMessage("cycleEnd");
    }
}
