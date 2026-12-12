package com.eriksonwilliam.revolvingcredit.account.domain;

import java.util.UUID;

public record AccountId(UUID value) {

    public AccountId {
        if (value == null) {
            throw new InvalidAccountDataException("id", "obrigatório");
        }
    }
}
