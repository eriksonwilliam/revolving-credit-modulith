package com.eriksonwilliam.revolvingcredit.account;

import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Reserva faturada num ciclo.
 *
 * @param reservationId identificador definido por quem reservou (a compra usa o próprio id)
 * @param amount valor reservado
 * @param reservedAt instante da reserva, em UTC
 */
public record BilledReservation(UUID reservationId, Money amount, Instant reservedAt) {

    public BilledReservation {
        Objects.requireNonNull(reservationId, "reservationId");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(reservedAt, "reservedAt");
    }
}
