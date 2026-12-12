package com.eriksonwilliam.revolvingcredit.account;

import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.util.Objects;
import java.util.UUID;

/**
 * Pedido de reserva de limite.
 *
 * @param reservationId identificador da reserva, definido por quem pede (a compra usa o próprio id)
 * @param customerId cliente dono da conta
 * @param amount valor a reservar, maior que zero
 */
public record LimitReservation(UUID reservationId, UUID customerId, Money amount) {

    public LimitReservation {
        Objects.requireNonNull(reservationId, "reservationId");
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(amount, "amount");
    }
}
