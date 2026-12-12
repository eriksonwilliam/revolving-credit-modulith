package com.eriksonwilliam.revolvingcredit.creditline.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.eriksonwilliam.revolvingcredit.creditline.domain.CreditLineId;
import com.eriksonwilliam.revolvingcredit.creditline.domain.CreditLineStatus;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class OpenCreditLineTest {

    private static final Instant AGORA = Instant.parse("2026-03-01T09:30:00Z");
    private static final UUID CLIENTE = new UUID(0, 99);

    private final InMemoryCreditLineRepository repository = new InMemoryCreditLineRepository();
    private final AtomicInteger sequencia = new AtomicInteger();
    private final OpenCreditLine openCreditLine = new OpenCreditLine(
            repository,
            () -> new CreditLineId(new UUID(0, sequencia.incrementAndGet())),
            Clock.fixed(AGORA, ZoneOffset.UTC));

    @Test
    void abreLinhaPendenteParaOCliente() {
        assertThat(openCreditLine.execute(CLIENTE)).isTrue();

        var linha = repository.findByCustomerId(CLIENTE).orElseThrow();
        assertThat(linha.id()).isEqualTo(new CreditLineId(new UUID(0, 1)));
        assertThat(linha.status()).isEqualTo(CreditLineStatus.PENDING);
        assertThat(linha.createdAt()).isEqualTo(AGORA);
    }

    @Test
    void reentregaDoMesmoClienteNaoAbreSegundaLinha() {
        openCreditLine.execute(CLIENTE);

        for (int entrega = 0; entrega < 3; entrega++) {
            assertThat(openCreditLine.execute(CLIENTE)).isFalse();
        }

        assertThat(repository.byCustomer).hasSize(1);
        assertThat(repository.findByCustomerId(CLIENTE).orElseThrow().id())
                .isEqualTo(new CreditLineId(new UUID(0, 1)));
    }

    @Test
    void clientesDiferentesTemLinhasDiferentes() {
        openCreditLine.execute(CLIENTE);
        openCreditLine.execute(new UUID(0, 100));

        assertThat(repository.byCustomer).hasSize(2);
    }
}
