package com.eriksonwilliam.revolvingcredit.creditline.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.creditline.CreditLimitApproved;
import com.eriksonwilliam.revolvingcredit.creditline.domain.CreditLine;
import com.eriksonwilliam.revolvingcredit.creditline.domain.CreditLineId;
import com.eriksonwilliam.revolvingcredit.creditline.domain.CreditLineStateException;
import com.eriksonwilliam.revolvingcredit.creditline.domain.CreditLineStatus;
import com.eriksonwilliam.revolvingcredit.creditline.domain.InvalidCreditLineDataException;
import com.eriksonwilliam.revolvingcredit.shared.InvalidMoneyException;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ApproveCreditLimitTest {

    private static final Instant ABERTURA = Instant.parse("2026-03-01T09:30:00Z");
    private static final Instant AGORA = ABERTURA.plusSeconds(3600);
    private static final UUID CLIENTE = new UUID(0, 99);
    private static final CreditLineId LINHA = new CreditLineId(new UUID(0, 1));

    private final InMemoryCreditLineRepository repository = new InMemoryCreditLineRepository();
    private final List<Object> publicados = new ArrayList<>();
    private final ApproveCreditLimit approveCreditLimit =
            new ApproveCreditLimit(repository, publicados::add, Clock.fixed(AGORA, ZoneOffset.UTC));

    @BeforeEach
    void linhaPendente() {
        repository.addIfAbsent(CreditLine.open(LINHA, CLIENTE, ABERTURA));
    }

    private static ApproveCreditLimitCommand comando(String valor) {
        return new ApproveCreditLimitCommand(CLIENTE, new BigDecimal(valor), "BRL");
    }

    @Test
    void aprovaComOValorDeQuemChamaEPublicaOEvento() {
        var id = approveCreditLimit.execute(comando("2500.500"));

        var esperado = Money.of(new BigDecimal("2500.50"), "BRL");
        assertThat(id).isEqualTo(LINHA.value());
        var gravada = repository.findByCustomerId(CLIENTE).orElseThrow();
        assertThat(gravada.status()).isEqualTo(CreditLineStatus.APPROVED);
        assertThat(gravada.approvedLimit()).contains(esperado);
        assertThat(gravada.approvedAt()).contains(AGORA);
        assertThat(gravada.version()).isEqualTo(1);
        assertThat(publicados).containsExactly(new CreditLimitApproved(LINHA.value(), CLIENTE, esperado, AGORA));
    }

    @Test
    void clienteSemLinhaNaoPublica() {
        var desconhecido = new UUID(0, 404);

        assertThatThrownBy(() -> approveCreditLimit.execute(
                new ApproveCreditLimitCommand(desconhecido, BigDecimal.TEN, "BRL")))
                .isInstanceOf(CreditLineNotFoundException.class)
                .hasMessageContaining(desconhecido.toString());
        assertThat(publicados).isEmpty();
    }

    @Test
    void segundaAprovacaoNaoPublicaDeNovo() {
        approveCreditLimit.execute(comando("1000"));
        publicados.clear();

        assertThatThrownBy(() -> approveCreditLimit.execute(comando("2000")))
                .isInstanceOf(CreditLineStateException.class);
        assertThat(publicados).isEmpty();
        assertThat(repository.findByCustomerId(CLIENTE).orElseThrow().approvedLimit())
                .contains(Money.of(new BigDecimal("1000"), "BRL"));
    }

    @Test
    void limiteNaoPositivoNaoGravaNemPublica() {
        assertThatThrownBy(() -> approveCreditLimit.execute(comando("0")))
                .isInstanceOf(InvalidCreditLineDataException.class);

        assertThat(repository.findByCustomerId(CLIENTE).orElseThrow().status()).isEqualTo(CreditLineStatus.PENDING);
        assertThat(publicados).isEmpty();
    }

    @Test
    void valorOuMoedaInvalidosSaoRejeitadosAntesDeConsultar() {
        assertThatThrownBy(() -> approveCreditLimit.execute(new ApproveCreditLimitCommand(CLIENTE, null, "BRL")))
                .isInstanceOf(InvalidMoneyException.class);
        assertThatThrownBy(() -> approveCreditLimit.execute(
                new ApproveCreditLimitCommand(CLIENTE, BigDecimal.TEN, "XYZ")))
                .isInstanceOf(InvalidMoneyException.class);
        assertThatThrownBy(() -> approveCreditLimit.execute(comando("1500.001")))
                .isInstanceOf(InvalidMoneyException.class)
                .hasMessageContaining("casas decimais");
        assertThatThrownBy(() -> approveCreditLimit.execute(comando("100000000000000000")))
                .isInstanceOf(InvalidMoneyException.class)
                .hasMessageContaining("limite de entrada");
        assertThat(publicados).isEmpty();
    }

    @Test
    void aprovacaoQuePerdeACorridaNaGravacaoNaoPublica() {
        var outraOperacao = new InMemoryCreditLineRepository() {
            @Override
            public void update(CreditLine creditLine) {
                throw new ConcurrentCreditLineUpdateException(creditLine.id().value());
            }
        };
        outraOperacao.addIfAbsent(CreditLine.open(LINHA, CLIENTE, ABERTURA));
        var perdedora = new ApproveCreditLimit(outraOperacao, publicados::add, Clock.fixed(AGORA, ZoneOffset.UTC));

        assertThatThrownBy(() -> perdedora.execute(comando("1000")))
                .isInstanceOf(ConcurrentCreditLineUpdateException.class)
                .hasMessageContaining(LINHA.value().toString());
        assertThat(publicados).isEmpty();
    }

    @Test
    void fakeRejeitaGravacaoComVersaoDesatualizada() {
        var lidaAntes = repository.findByCustomerId(CLIENTE).orElseThrow();
        approveCreditLimit.execute(comando("1000"));

        lidaAntes.approve(Money.of(BigDecimal.TEN, "BRL"), AGORA);

        assertThatThrownBy(() -> repository.update(lidaAntes))
                .isInstanceOf(ConcurrentCreditLineUpdateException.class);
    }
}
