package com.eriksonwilliam.revolvingcredit.account.domain;

import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.time.Instant;
import java.util.UUID;

/** Pagamento aplicado ao saldo devedor; registrado para que cada baixa seja rastreável. */
public record AppliedPayment(UUID id, AccountId accountId, Money amount, Instant createdAt) {
}
