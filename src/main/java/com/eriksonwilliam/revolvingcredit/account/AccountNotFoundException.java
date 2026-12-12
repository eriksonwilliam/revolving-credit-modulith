package com.eriksonwilliam.revolvingcredit.account;

import java.util.UUID;

/** O cliente não tem conta: o limite ainda não foi aprovado ou o evento ainda não chegou. */
public class AccountNotFoundException extends RuntimeException {

    public AccountNotFoundException(UUID customerId) {
        super("Conta do cliente %s não encontrada".formatted(customerId));
    }
}
