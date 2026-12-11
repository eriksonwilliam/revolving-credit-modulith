package com.eriksonwilliam.revolvingcredit.creditline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CreditLimitApprovedTest {

    private static final UUID LINHA = new UUID(1, 1);
    private static final UUID CLIENTE = new UUID(2, 2);
    private static final Money LIMITE = Money.of(new BigDecimal("1500"), "BRL");

    @Test
    void construtorCurtoUsaAVersaoAtualDoContrato() {
        var evento = new CreditLimitApproved(LINHA, CLIENTE, LIMITE, Instant.EPOCH);

        assertThat(evento.version()).isEqualTo(CreditLimitApproved.CURRENT_VERSION).isEqualTo(1);
    }

    @Test
    void exigeTodosOsCampos() {
        assertThatThrownBy(() -> new CreditLimitApproved(null, CLIENTE, LIMITE, Instant.EPOCH))
                .hasMessage("creditLineId");
        assertThatThrownBy(() -> new CreditLimitApproved(LINHA, null, LIMITE, Instant.EPOCH))
                .hasMessage("customerId");
        assertThatThrownBy(() -> new CreditLimitApproved(LINHA, CLIENTE, null, Instant.EPOCH))
                .hasMessage("approvedLimit");
        assertThatThrownBy(() -> new CreditLimitApproved(LINHA, CLIENTE, LIMITE, null))
                .hasMessage("occurredAt");
    }

    @Test
    void contratoTemIdentificadoresLimiteEMetadados() {
        assertThat(CreditLimitApproved.class.getRecordComponents())
                .extracting(component -> component.getName())
                .containsExactly("creditLineId", "customerId", "approvedLimit", "occurredAt", "version");
    }
}
