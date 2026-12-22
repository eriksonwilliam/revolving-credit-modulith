package com.eriksonwilliam.revolvingcredit.purchase.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eriksonwilliam.revolvingcredit.account.AccountLimits;
import com.eriksonwilliam.revolvingcredit.account.AccountNotFoundException;
import com.eriksonwilliam.revolvingcredit.account.InsufficientAvailableLimitException;
import com.eriksonwilliam.revolvingcredit.account.LimitReservation;
import com.eriksonwilliam.revolvingcredit.purchase.application.PurchaseRefusedException.Reason;
import com.eriksonwilliam.revolvingcredit.purchase.domain.InvalidPurchaseDataException;
import com.eriksonwilliam.revolvingcredit.purchase.domain.Purchase;
import com.eriksonwilliam.revolvingcredit.purchase.domain.PurchaseId;
import com.eriksonwilliam.revolvingcredit.purchase.domain.PurchaseStatus;
import com.eriksonwilliam.revolvingcredit.shared.CurrencyMismatchException;
import com.eriksonwilliam.revolvingcredit.shared.InvalidMoneyException;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class AuthorizePurchaseTest {

    private static final Instant AGORA = Instant.parse("2026-03-01T09:30:00Z");
    private static final UUID CLIENTE = new UUID(0, 99);
    private static final UUID COMPRA = new UUID(0, 1);
    private static final UUID CHAVE = new UUID(0, 2);

    private final List<Purchase> gravadas = new ArrayList<>();
    private final List<LimitReservation> reservas = new ArrayList<>();

    private AuthorizePurchase comConta(AccountLimits conta) {
        var repository = new PurchaseRepository() {
            @Override
            public boolean claimKey(String ownerSubject, UUID idempotencyKey, Purchase purchase) {
                return true;
            }

            @Override
            public Optional<Purchase> findByKey(String ownerSubject, UUID idempotencyKey) {
                return Optional.empty();
            }

            @Override
            public void add(Purchase purchase) {
                gravadas.add(purchase);
            }
        };
        return new AuthorizePurchase(repository, () -> new PurchaseId(COMPRA), conta,
                Clock.fixed(AGORA, ZoneOffset.UTC));
    }

    private AuthorizePurchase contaQueRecusa(Function<LimitReservation, RuntimeException> recusa) {
        return comConta(pedido -> {
            throw recusa.apply(pedido);
        });
    }

    private static AuthorizePurchaseCommand comando(String valor) {
        return new AuthorizePurchaseCommand("dono-teste", CHAVE, CLIENTE, new BigDecimal(valor), "BRL");
    }

    @Test
    void reservaOLimiteComOIdDaCompraEGravaACompra() {
        var id = comConta(reservas::add).execute(comando("400.000"));

        var valor = Money.of(new BigDecimal("400.00"), "BRL");
        assertThat(id.purchaseId()).isEqualTo(COMPRA);
        assertThat(id.replayed()).isFalse();
        assertThat(reservas).containsExactly(new LimitReservation(COMPRA, CLIENTE, valor));
        assertThat(gravadas).singleElement().satisfies(compra -> {
            assertThat(compra.id()).isEqualTo(new PurchaseId(COMPRA));
            assertThat(compra.amount()).isEqualTo(valor);
            assertThat(compra.status()).isEqualTo(PurchaseStatus.AUTHORIZED);
            assertThat(compra.authorizedAt()).isEqualTo(AGORA);
        });
    }

    @Test
    void semLimiteDisponivelRecusaSemGravar() {
        var recusa = assertThatThrownBy(() -> contaQueRecusa(
                pedido -> new InsufficientAvailableLimitException(pedido.customerId())).execute(comando("1")));

        recusa.isInstanceOfSatisfying(PurchaseRefusedException.class, erro ->
                assertThat(erro.reason()).isEqualTo(Reason.INSUFFICIENT_AVAILABLE_LIMIT))
                .hasMessage("Compra recusada: INSUFFICIENT_AVAILABLE_LIMIT")
                .hasCauseInstanceOf(InsufficientAvailableLimitException.class);
        assertThat(gravadas).isEmpty();
    }

    @Test
    void semContaRecusaSemGravar() {
        assertThatThrownBy(() -> contaQueRecusa(pedido -> new AccountNotFoundException(pedido.customerId()))
                .execute(comando("1")))
                .isInstanceOfSatisfying(PurchaseRefusedException.class, erro ->
                        assertThat(erro.reason()).isEqualTo(Reason.ACCOUNT_NOT_FOUND));
        assertThat(gravadas).isEmpty();
    }

    @Test
    void moedaDiferenteDaContaRecusaSemGravar() {
        assertThatThrownBy(() -> contaQueRecusa(pedido -> new CurrencyMismatchException(
                Currency.getInstance("USD"), pedido.amount().currency())).execute(comando("1")))
                .isInstanceOfSatisfying(PurchaseRefusedException.class, erro ->
                        assertThat(erro.reason()).isEqualTo(Reason.CURRENCY_MISMATCH));
        assertThat(gravadas).isEmpty();
    }

    @Test
    void valorComMaisDeDuasCasasOuForaDoTetoEhRecusadoSemReservarNemGravar() {
        var caso = comConta(reservas::add);

        for (var valor : new String[] {"400.005", "0.001", "100000000000000000", "-100000000000000000"}) {
            assertThatThrownBy(() -> caso.execute(comando(valor))).isInstanceOf(InvalidMoneyException.class);
        }
        assertThat(caso.execute(comando("99999999999999999.99")).purchaseId()).isEqualTo(COMPRA);
        assertThat(reservas).hasSize(1);
        assertThat(gravadas).hasSize(1);
    }

    @Test
    void valorInvalidoNaoChegaAConta() {
        var caso = comConta(reservas::add);

        assertThatThrownBy(() -> caso.execute(comando("0"))).isInstanceOf(InvalidPurchaseDataException.class);
        assertThatThrownBy(() -> caso.execute(new AuthorizePurchaseCommand("dono-teste", CHAVE, CLIENTE, null,
                "BRL")))
                .isInstanceOf(InvalidMoneyException.class);
        assertThatThrownBy(() -> caso.execute(new AuthorizePurchaseCommand("dono-teste", CHAVE, CLIENTE,
                BigDecimal.ONE, "brl")))
                .isInstanceOf(InvalidMoneyException.class);
        assertThat(reservas).isEmpty();
        assertThat(gravadas).isEmpty();
    }

    @Test
    void outrasFalhasDaContaNaoSaoTraduzidas() {
        var falha = new IllegalStateException("falha inesperada");

        assertThatThrownBy(() -> contaQueRecusa(pedido -> falha).execute(comando("1"))).isSameAs(falha);
        assertThat(gravadas).isEmpty();
    }
}
