package com.eriksonwilliam.revolvingcredit.account;

import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.util.Objects;
import java.util.UUID;

/**
 * Pedido de baixa no saldo devedor.
 *
 * @param paymentId identificador do pagamento, definido por quem paga; aplicado uma única vez
 * @param customerId cliente dono da conta
 * @param amount valor pago, maior que zero
 */
public record BalancePayment(UUID paymentId, UUID customerId, Money amount) {

    public BalancePayment {
        Objects.requireNonNull(paymentId, "paymentId");
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(amount, "amount");
    }
}
