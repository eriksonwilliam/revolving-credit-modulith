package com.eriksonwilliam.revolvingcredit.purchase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.purchase.application.AuthorizePurchaseCommand;
import com.eriksonwilliam.revolvingcredit.purchase.application.PurchaseRefusedException;
import com.eriksonwilliam.revolvingcredit.purchase.application.PurchaseRefusedException.Reason;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/** Autorização e recusa ponta a ponta: cliente → limite → conta → compra. */
class PurchaseAuthorizationIT extends PurchaseIntegrationTest {

    @Autowired
    private TransactionTemplate transaction;

    private static BigDecimal reais(String valor) {
        return new BigDecimal(valor).setScale(2);
    }

    private void assertSemEfeitoColateral(UUID cliente, Object atualizadaEm) {
        var conta = conta(cliente);
        assertThat(conta.get("reserved_amount")).isEqualTo(reais("0"));
        assertThat(conta.get("available")).isEqualTo(conta.get("total_limit"));
        assertThat(conta.get("updated_at")).isEqualTo(atualizadaEm);
        assertThat(count("select count(*) from purchase")).isZero();
        assertThat(count("select count(*) from account_limit_reservation")).isZero();
    }

    private static void recusadaPor(Runnable compra, Reason motivo) {
        assertThatThrownBy(compra::run).isInstanceOfSatisfying(PurchaseRefusedException.class,
                erro -> assertThat(erro.reason()).isEqualTo(motivo));
    }

    @Test
    void compraDentroDoLimiteEhAutorizadaEReservaOValor() {
        var cliente = clienteComLimite("1000");

        var compra = comprar(cliente, "400");

        var conta = conta(cliente);
        assertThat(conta.get("reserved_amount")).isEqualTo(reais("400"));
        assertThat(conta.get("available")).isEqualTo(reais("600"));
        assertThat(conta.get("outstanding_balance")).isEqualTo(reais("0"));
        var gravada = jdbc.sql("select customer_id, amount, currency, status from purchase where id = :id")
                .param("id", compra).query().singleRow();
        assertThat(gravada.get("customer_id")).isEqualTo(cliente);
        assertThat(gravada.get("amount")).isEqualTo(reais("400"));
        assertThat(gravada.get("currency")).isEqualTo("BRL");
        assertThat(gravada.get("status")).isEqualTo("AUTHORIZED");
        assertThat(jdbc.sql("select amount from account_limit_reservation where id = :id")
                .param("id", compra).query(BigDecimal.class).single())
                .as("a reserva usa o id da compra")
                .isEqualTo(reais("400"));
    }

    @Test
    void compraNoValorExatoDoDisponivelPassaEAProximaEhRecusada() {
        var cliente = clienteComLimite("1000");
        comprar(cliente, "600");

        comprar(cliente, "400");

        assertThat(conta(cliente).get("available")).isEqualTo(reais("0"));
        recusadaPor(() -> comprar(cliente, "0.01"), Reason.INSUFFICIENT_AVAILABLE_LIMIT);
        assertThat(count("select count(*) from purchase")).isEqualTo(2);
    }

    @Test
    void semLimiteDisponivelAcompraEhRecusadaSemEfeitoColateral() {
        var cliente = clienteComLimite("1000");
        var antes = conta(cliente).get("updated_at");

        recusadaPor(() -> comprar(cliente, "1000.01"), Reason.INSUFFICIENT_AVAILABLE_LIMIT);

        assertSemEfeitoColateral(cliente, antes);
    }

    @Test
    void compraEmOutraMoedaEhRecusadaSemEfeitoColateral() {
        var cliente = clienteComLimite("1000");
        var antes = conta(cliente).get("updated_at");

        recusadaPor(() -> authorizePurchase.execute(new AuthorizePurchaseCommand("dono-teste", UUID.randomUUID(),
                cliente, BigDecimal.TEN, "USD")),
                Reason.CURRENCY_MISMATCH);

        assertSemEfeitoColateral(cliente, antes);
    }

    @Test
    void clienteSemContaTemACompraRecusada() {
        recusadaPor(() -> comprar(UUID.randomUUID(), "10"), Reason.ACCOUNT_NOT_FOUND);

        assertThat(count("select count(*) from purchase")).isZero();
        assertThat(count("select count(*) from account_limit_reservation")).isZero();
    }

    @Test
    void reservaECompraSaoGravadasNaMesmaTransacao() {
        var cliente = clienteComLimite("1000");
        var antes = conta(cliente).get("updated_at");
        long[] dentroDaTransacao = new long[3];

        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            comprar(cliente, "400");
            dentroDaTransacao[0] = count("select count(*) from purchase");
            dentroDaTransacao[1] = count("select count(*) from account_limit_reservation");
            dentroDaTransacao[2] = count("select count(*) from account where reserved_amount = 400");
            throw new IllegalStateException("falha simulada depois da compra");
        })).hasMessage("falha simulada depois da compra");

        assertThat(dentroDaTransacao).containsExactly(1, 1, 1);
        assertSemEfeitoColateral(cliente, antes);
    }
}
