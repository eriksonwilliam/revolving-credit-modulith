package com.eriksonwilliam.revolvingcredit.creditline.domain;

import java.util.UUID;

public record CreditLineId(UUID value) {

    public CreditLineId {
        if (value == null) {
            throw new InvalidCreditLineDataException("id", "obrigatório");
        }
    }
}
