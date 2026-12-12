package com.eriksonwilliam.revolvingcredit.creditline.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.creditline.CreditLineIntegrationTest;
import com.eriksonwilliam.revolvingcredit.creditline.application.ConcurrentCreditLineUpdateException;
import com.eriksonwilliam.revolvingcredit.creditline.domain.CreditLine;
import com.eriksonwilliam.revolvingcredit.creditline.domain.CreditLineId;
import com.eriksonwilliam.revolvingcredit.creditline.domain.CreditLineStatus;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

class JdbcCreditLineRepositoryIT extends CreditLineIntegrationTest {

    private static final Instant ABERTURA = Instant.parse("2026-03-01T09:30:00.123456Z");
    private static final Instant APROVACAO = ABERTURA.plus(1, ChronoUnit.HOURS);

    private JdbcCreditLineRepository repository() {
        return new JdbcCreditLineRepository(jdbc);
    }

    private static CreditLine pendente(UUID cliente) {
        return CreditLine.open(new CreditLineId(UUID.randomUUID()), cliente, ABERTURA);
    }

    @Test
    void gravaELeLinhaPendente() {
        var cliente = UUID.randomUUID();
        var linha = pendente(cliente);

        assertThat(repository().addIfAbsent(linha)).isTrue();

        var lida = repository().findByCustomerId(cliente).orElseThrow();
        assertThat(lida.id()).isEqualTo(linha.id());
        assertThat(lida.status()).isEqualTo(CreditLineStatus.PENDING);
        assertThat(lida.approvedLimit()).isEmpty();
        assertThat(lida.approvedAt()).isEmpty();
        assertThat(lida.createdAt()).isEqualTo(ABERTURA);
        assertThat(lida.version()).isZero();
    }

    @Test
    void segundaLinhaDoMesmoClienteNaoEhGravada() {
        var cliente = UUID.randomUUID();
        var primeira = pendente(cliente);
        repository().addIfAbsent(primeira);

        assertThat(repository().addIfAbsent(pendente(cliente))).isFalse();

        assertThat(count("select count(*) from credit_line")).isEqualTo(1);
        assertThat(repository().findByCustomerId(cliente).orElseThrow().id()).isEqualTo(primeira.id());
    }

    @Test
    void clienteSemLinha() {
        assertThat(repository().findByCustomerId(UUID.randomUUID())).isEmpty();
    }

    @Test
    void aprovacaoGravaMoneyComoNumericEMoedaEIncrementaAVersao() {
        var cliente = UUID.randomUUID();
        repository().addIfAbsent(pendente(cliente));
        var linha = repository().findByCustomerId(cliente).orElseThrow();
        linha.approve(Money.of(new BigDecimal("12345678901234567.895"), "USD"), APROVACAO);

        repository().update(linha);

        var lida = repository().findByCustomerId(cliente).orElseThrow();
        assertThat(lida.status()).isEqualTo(CreditLineStatus.APPROVED);
        assertThat(lida.approvedLimit()).contains(Money.of(new BigDecimal("12345678901234567.90"), "USD"));
        assertThat(lida.approvedAt()).contains(APROVACAO);
        assertThat(lida.updatedAt()).isEqualTo(APROVACAO);
        assertThat(lida.version()).isEqualTo(1);
        var colunas = jdbc.sql("select approved_limit_amount, approved_limit_currency from credit_line")
                .query().singleRow();
        assertThat(colunas.get("approved_limit_amount")).isEqualTo(new BigDecimal("12345678901234567.90"));
        assertThat(colunas.get("approved_limit_currency")).isEqualTo("USD");
    }

    @Test
    void gravacaoComVersaoDesatualizadaEhRejeitada() {
        var cliente = UUID.randomUUID();
        repository().addIfAbsent(pendente(cliente));
        var primeiraLeitura = repository().findByCustomerId(cliente).orElseThrow();
        var segundaLeitura = repository().findByCustomerId(cliente).orElseThrow();
        primeiraLeitura.approve(Money.of(BigDecimal.TEN, "BRL"), APROVACAO);
        segundaLeitura.approve(Money.of(BigDecimal.ONE, "BRL"), APROVACAO);
        repository().update(primeiraLeitura);

        assertThatThrownBy(() -> repository().update(segundaLeitura))
                .isInstanceOf(ConcurrentCreditLineUpdateException.class)
                .hasMessageContaining(segundaLeitura.id().value().toString());

        assertThat(repository().findByCustomerId(cliente).orElseThrow().approvedLimit())
                .contains(Money.of(BigDecimal.TEN, "BRL"));
    }

    @Test
    void constraintsRepetemAsInvariantesDoDominio() {
        var aprovadaSemLimite = """
                insert into credit_line (id, customer_id, status, created_at, updated_at, approved_at, version)
                values (gen_random_uuid(), gen_random_uuid(), 'APPROVED', now(), now(), now(), 0)
                """;
        var aprovadaComLimiteZero = """
                insert into credit_line (id, customer_id, status, approved_limit_amount, approved_limit_currency,
                    created_at, updated_at, approved_at, version)
                values (gen_random_uuid(), gen_random_uuid(), 'APPROVED', 0, 'BRL', now(), now(), now(), 0)
                """;
        var pendenteComLimite = """
                insert into credit_line (id, customer_id, status, approved_limit_amount, approved_limit_currency,
                    created_at, updated_at, version)
                values (gen_random_uuid(), gen_random_uuid(), 'PENDING', 10, 'BRL', now(), now(), 0)
                """;
        var moedaMinuscula = """
                insert into credit_line (id, customer_id, status, approved_limit_amount, approved_limit_currency,
                    created_at, updated_at, approved_at, version)
                values (gen_random_uuid(), gen_random_uuid(), 'APPROVED', 10, 'brl', now(), now(), now(), 0)
                """;

        for (var sql : new String[] {aprovadaSemLimite, aprovadaComLimiteZero, pendenteComLimite, moedaMinuscula}) {
            assertThatThrownBy(() -> jdbc.sql(sql).update()).isInstanceOf(DataIntegrityViolationException.class);
        }
        assertThat(count("select count(*) from credit_line")).isZero();
    }
}
