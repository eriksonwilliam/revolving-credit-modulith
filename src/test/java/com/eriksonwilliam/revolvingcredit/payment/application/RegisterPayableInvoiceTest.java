package com.eriksonwilliam.revolvingcredit.payment.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.payment.domain.InvalidPayableInvoiceException;
import com.eriksonwilliam.revolvingcredit.payment.domain.PayableInvoice;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RegisterPayableInvoiceTest {

    private static final Instant AGORA = Instant.parse("2026-03-01T00:01:00Z");
    private static final Instant CORTE = Instant.parse("2026-03-01T00:00:00Z");
    private static final UUID FATURA = new UUID(0, 1);
    private static final UUID CLIENTE = new UUID(0, 2);

    /** Fake com a mesma unicidade da tabela: um registro por fatura, nunca sobrescrito. */
    private final Map<UUID, PayableInvoice> gravadas = new LinkedHashMap<>();
    private final RegisterPayableInvoice registrar = new RegisterPayableInvoice(
            fatura -> gravadas.putIfAbsent(fatura.invoiceId(), fatura) == null, Clock.fixed(AGORA, ZoneOffset.UTC));

    private static Money brl(String valor) {
        return Money.of(new BigDecimal(valor), "BRL");
    }

    private static RegisterPayableInvoiceCommand comando(String total, int versao) {
        return new RegisterPayableInvoiceCommand(FATURA, CLIENTE, CORTE, brl(total), 3, CORTE.plusSeconds(1), versao);
    }

    @Test
    void registraAFaturaAPagarComOTotalDoFechamento() {
        assertThat(registrar.execute(comando("400", 1))).isTrue();

        assertThat(gravadas).containsExactly(Map.entry(FATURA, new PayableInvoice(
                FATURA, CLIENTE, CORTE, brl("400"), 3, CORTE.plusSeconds(1), AGORA)));
    }

    @Test
    void reentregaNaoDuplicaNemAlteraOValor() {
        registrar.execute(comando("400", 1));

        assertThat(registrar.execute(comando("400", 1))).isFalse();
        assertThat(registrar.execute(comando("999", 1))).isFalse();

        assertThat(gravadas).hasSize(1);
        assertThat(gravadas.get(FATURA).amountDue()).isEqualTo(brl("400"));
    }

    @Test
    void versaoDesconhecidaEhRecusadaSemGravar() {
        for (int versao : new int[] {0, 2}) {
            assertThatThrownBy(() -> registrar.execute(comando("400", versao)))
                    .isInstanceOf(UnsupportedEventVersionException.class)
                    .hasMessageContaining(String.valueOf(versao));
        }
        assertThat(gravadas).isEmpty();
        assertThat(RegisterPayableInvoice.SUPPORTED_EVENT_VERSION).isEqualTo(1);
    }

    @Test
    void totalNegativoEhRecusadoSemGravar() {
        assertThatThrownBy(() -> registrar.execute(comando("-1", 1)))
                .isInstanceOfSatisfying(InvalidPayableInvoiceException.class,
                        erro -> assertThat(erro.field()).isEqualTo("amountDue"));
        assertThat(gravadas).isEmpty();
    }
}
