package com.eriksonwilliam.revolvingcredit.account;

import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Resultado do faturamento de um ciclo.
 *
 * @param customerId cliente dono da conta
 * @param cycleEnd corte faturado
 * @param total soma das reservas faturadas, zero se não houver nenhuma
 * @param reservations reservas faturadas, em ordem de criação
 */
public record BilledCycle(UUID customerId, Instant cycleEnd, Money total, List<BilledReservation> reservations) {

    public BilledCycle {
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(cycleEnd, "cycleEnd");
        Objects.requireNonNull(total, "total");
        reservations = List.copyOf(Objects.requireNonNull(reservations, "reservations"));
    }
}
