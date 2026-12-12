package com.eriksonwilliam.revolvingcredit.account.application;

import com.eriksonwilliam.revolvingcredit.account.AccountNotFoundException;
import com.eriksonwilliam.revolvingcredit.account.domain.Account;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;

/** Caso de uso: consultar a conta do cliente, sem bloqueá-la. */
public class FindAccount {

    private final AccountRepository repository;

    public FindAccount(AccountRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public Account execute(UUID customerId) {
        return repository.findByCustomerId(customerId).orElseThrow(() -> new AccountNotFoundException(customerId));
    }
}
