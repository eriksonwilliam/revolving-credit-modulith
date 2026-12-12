package com.eriksonwilliam.revolvingcredit.account.domain;

import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.time.Instant;
import java.util.UUID;

/** Reserva feita na conta; registrada para que o reservado seja rastreável reserva a reserva. */
public record Reservation(UUID id, AccountId accountId, Money amount, Instant createdAt) {
}
