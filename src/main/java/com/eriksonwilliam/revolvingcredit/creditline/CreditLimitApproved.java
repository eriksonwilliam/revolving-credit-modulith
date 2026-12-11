package com.eriksonwilliam.revolvingcredit.creditline;

import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Contrato público: o limite de crédito de um cliente foi aprovado.
 *
 * <p>Evolução: mudanças só aditivas. Uma mudança incompatível vira um novo
 * {@code version}, e consumidores devem tolerar versões que não conhecem.
 *
 * @param creditLineId identificador da linha de crédito
 * @param customerId identificador do cliente, como publicado pelo {@code customer}
 * @param approvedLimit limite aprovado
 * @param occurredAt instante da aprovação, em UTC
 * @param version versão do contrato
 */
public record CreditLimitApproved(UUID creditLineId, UUID customerId, Money approvedLimit, Instant occurredAt,
        int version) {

    public static final int CURRENT_VERSION = 1;

    public CreditLimitApproved {
        Objects.requireNonNull(creditLineId, "creditLineId");
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(approvedLimit, "approvedLimit");
        Objects.requireNonNull(occurredAt, "occurredAt");
    }

    public CreditLimitApproved(UUID creditLineId, UUID customerId, Money approvedLimit, Instant occurredAt) {
        this(creditLineId, customerId, approvedLimit, occurredAt, CURRENT_VERSION);
    }
}
