package com.eriksonwilliam.revolvingcredit.creditline.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.creditline.CreditLimitApproved;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CreditLineTest {

    private static final CreditLineId ID = new CreditLineId(new UUID(0, 1));
    private static final UUID CLIENTE = new UUID(0, 99);
    private static final Instant ABERTURA = Instant.parse("2026-03-01T09:30:00Z");
    private static final Instant APROVACAO = ABERTURA.plusSeconds(60);
    private static final Money LIMITE = Money.of(new BigDecimal("1500.00"), "BRL");

    private static CreditLine pendente() {
        return CreditLine.open(ID, CLIENTE, ABERTURA);
    }

    private static InvalidCreditLineDataException invalido(Runnable acao) {
        try {
            acao.run();
        } catch (InvalidCreditLineDataException esperado) {
            return esperado;
        }
        throw new AssertionError("esperava InvalidCreditLineDataException");
    }

    @Test
    void aberturaCriaLinhaPendenteSemLimiteNemEvento() {
        var linha = pendente();

        assertThat(linha.id()).isEqualTo(ID);
        assertThat(linha.customerId()).isEqualTo(CLIENTE);
        assertThat(linha.status()).isEqualTo(CreditLineStatus.PENDING);
        assertThat(linha.approvedLimit()).isEmpty();
        assertThat(linha.approvedAt()).isEmpty();
        assertThat(linha.createdAt()).isEqualTo(ABERTURA);
        assertThat(linha.updatedAt()).isEqualTo(ABERTURA);
        assertThat(linha.version()).isZero();
        assertThat(linha.pullDomainEvents()).isEmpty();
    }

    @Test
    void aprovacaoRegistraOLimiteEPublicaCreditLimitApproved() {
        var linha = pendente();

        linha.approve(LIMITE, APROVACAO);

        assertThat(linha.status()).isEqualTo(CreditLineStatus.APPROVED);
        assertThat(linha.approvedLimit()).contains(LIMITE);
        assertThat(linha.approvedAt()).contains(APROVACAO);
        assertThat(linha.updatedAt()).isEqualTo(APROVACAO);
        assertThat(linha.createdAt()).isEqualTo(ABERTURA);
        assertThat(linha.pullDomainEvents())
                .containsExactly(new CreditLimitApproved(ID.value(), CLIENTE, LIMITE, APROVACAO));
    }

    @Test
    void eventosSaoEntreguesUmaUnicaVez() {
        var linha = pendente();
        linha.approve(LIMITE, APROVACAO);

        assertThat(linha.pullDomainEvents()).hasSize(1);
        assertThat(linha.pullDomainEvents()).isEmpty();
    }

    @Test
    void aprovacaoNoMesmoInstanteDaAberturaEhPermitida() {
        var linha = pendente();

        linha.approve(LIMITE, ABERTURA);

        assertThat(linha.approvedAt()).contains(ABERTURA);
    }

    @Test
    void segundaAprovacaoEhRejeitadaSemNovoEvento() {
        var linha = pendente();
        linha.approve(LIMITE, APROVACAO);
        linha.pullDomainEvents();

        assertThatThrownBy(() -> linha.approve(Money.of(BigDecimal.TEN, "BRL"), APROVACAO.plusSeconds(1)))
                .isInstanceOf(CreditLineStateException.class)
                .hasMessage("Limite já aprovado para esta linha de crédito");
        assertThat(linha.approvedLimit()).contains(LIMITE);
        assertThat(linha.pullDomainEvents()).isEmpty();
    }

    @Test
    void limiteZeroOuNegativoEhRejeitado() {
        for (var valor : new String[] {"0", "0.004", "-1"}) {
            var linha = pendente();

            var erro = invalido(() -> linha.approve(Money.of(new BigDecimal(valor), "BRL"), APROVACAO));

            assertThat(erro.field()).isEqualTo("approvedLimit");
            assertThat(erro).hasMessageContaining("maior que zero");
            assertThat(linha.status()).isEqualTo(CreditLineStatus.PENDING);
            assertThat(linha.pullDomainEvents()).isEmpty();
        }
    }

    @Test
    void aprovacaoNaoPodeRetrocederNoTempo() {
        var linha = pendente();

        var erro = invalido(() -> linha.approve(LIMITE, ABERTURA.minusNanos(1_000)));

        assertThat(erro.field()).isEqualTo("updatedAt");
        assertThat(linha.status()).isEqualTo(CreditLineStatus.PENDING);
    }

    @Test
    void aprovacaoExigeLimiteEInstante() {
        var linha = pendente();

        assertThatThrownBy(() -> linha.approve(null, APROVACAO)).hasMessage("limit");
        assertThatThrownBy(() -> linha.approve(LIMITE, null)).hasMessage("now");
    }

    @Test
    void aberturaExigeIdentificadorClienteEInstante() {
        assertThatThrownBy(() -> CreditLine.open(null, CLIENTE, ABERTURA)).hasMessage("id");
        assertThat(invalido(() -> CreditLine.open(ID, null, ABERTURA)).field()).isEqualTo("customerId");
        assertThatThrownBy(() -> CreditLine.open(ID, CLIENTE, null)).hasMessage("createdAt");
    }

    @Test
    void restauraLinhaPendente() {
        var linha = CreditLine.restore(ID, CLIENTE, CreditLineStatus.PENDING, null, ABERTURA, APROVACAO, null, 3);

        assertThat(linha.status()).isEqualTo(CreditLineStatus.PENDING);
        assertThat(linha.updatedAt()).isEqualTo(APROVACAO);
        assertThat(linha.version()).isEqualTo(3);
        assertThat(linha.pullDomainEvents()).isEmpty();
    }

    @Test
    void restauraLinhaAprovadaSemRegistrarEvento() {
        var linha = CreditLine.restore(ID, CLIENTE, CreditLineStatus.APPROVED, LIMITE, ABERTURA, APROVACAO,
                APROVACAO, 1);

        assertThat(linha.approvedLimit()).contains(LIMITE);
        assertThat(linha.approvedAt()).contains(APROVACAO);
        assertThat(linha.pullDomainEvents()).isEmpty();
    }

    @Test
    void restauracaoRejeitaEstadoIncoerente() {
        var pendenteComLimite = invalido(() -> CreditLine.restore(
                ID, CLIENTE, CreditLineStatus.PENDING, LIMITE, ABERTURA, ABERTURA, null, 0));
        var pendenteComData = invalido(() -> CreditLine.restore(
                ID, CLIENTE, CreditLineStatus.PENDING, null, ABERTURA, ABERTURA, ABERTURA, 0));
        var aprovadaSemLimite = invalido(() -> CreditLine.restore(
                ID, CLIENTE, CreditLineStatus.APPROVED, null, ABERTURA, ABERTURA, ABERTURA, 0));
        var aprovadaSemData = invalido(() -> CreditLine.restore(
                ID, CLIENTE, CreditLineStatus.APPROVED, LIMITE, ABERTURA, ABERTURA, null, 0));
        var aprovadaComLimiteZero = invalido(() -> CreditLine.restore(
                ID, CLIENTE, CreditLineStatus.APPROVED, Money.of(BigDecimal.ZERO, "BRL"), ABERTURA, ABERTURA,
                ABERTURA, 0));
        var aprovadaAntesDeAbrir = invalido(() -> CreditLine.restore(
                ID, CLIENTE, CreditLineStatus.APPROVED, LIMITE, ABERTURA, ABERTURA, ABERTURA.minusSeconds(1), 0));

        assertThat(pendenteComLimite.field()).isEqualTo("approvedLimit");
        assertThat(pendenteComLimite).hasMessageContaining("só existe em linha aprovada");
        assertThat(pendenteComData).hasMessageContaining("só existe em linha aprovada");
        assertThat(aprovadaSemLimite).hasMessageContaining("obrigatório em linha aprovada");
        assertThat(aprovadaSemData).hasMessageContaining("obrigatório em linha aprovada");
        assertThat(aprovadaComLimiteZero).hasMessageContaining("maior que zero");
        assertThat(aprovadaAntesDeAbrir.field()).isEqualTo("approvedAt");
    }

    @Test
    void restauracaoRejeitaDatasEVersaoInvalidas() {
        var atualizadaAntesDeCriada = invalido(() -> CreditLine.restore(
                ID, CLIENTE, CreditLineStatus.PENDING, null, APROVACAO, ABERTURA, null, 0));
        var versaoNegativa = invalido(() -> CreditLine.restore(
                ID, CLIENTE, CreditLineStatus.PENDING, null, ABERTURA, ABERTURA, null, -1));

        assertThat(atualizadaAntesDeCriada.field()).isEqualTo("updatedAt");
        assertThat(versaoNegativa.field()).isEqualTo("version");
        assertThatThrownBy(() -> CreditLine.restore(ID, CLIENTE, null, null, ABERTURA, ABERTURA, null, 0))
                .hasMessage("status");
        assertThatThrownBy(() -> CreditLine.restore(ID, CLIENTE, CreditLineStatus.PENDING, null, ABERTURA, null,
                null, 0)).hasMessage("updatedAt");
    }

    @Test
    void igualdadePeloIdentificador() {
        var linha = pendente();
        var mesmaLinhaAprovada = CreditLine.restore(ID, new UUID(0, 7), CreditLineStatus.APPROVED, LIMITE,
                ABERTURA, APROVACAO, APROVACAO, 1);
        var outraLinha = CreditLine.open(new CreditLineId(new UUID(0, 2)), CLIENTE, ABERTURA);

        assertThat(linha).isEqualTo(mesmaLinhaAprovada).hasSameHashCodeAs(mesmaLinhaAprovada);
        assertThat(linha).isNotEqualTo(outraLinha).isNotEqualTo("outra coisa");
    }

    @Test
    void textoMostraSoIdentificadorESituacao() {
        assertThat(pendente()).hasToString("CreditLine[id=%s, status=PENDING]".formatted(ID.value()));
    }

    @Test
    void identificadorEhObrigatorio() {
        assertThat(invalido(() -> new CreditLineId(null)).field()).isEqualTo("id");
    }
}
