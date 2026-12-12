package com.eriksonwilliam.revolvingcredit.billing.domain;

import java.util.UUID;

public record InvoiceId(UUID value) {

    public InvoiceId {
        if (value == null) {
            throw new InvalidInvoiceDataException("id", "obrigatório");
        }
    }
}
