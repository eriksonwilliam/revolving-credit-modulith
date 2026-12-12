package com.eriksonwilliam.revolvingcredit.account.infrastructure.web;

import com.eriksonwilliam.revolvingcredit.account.application.FindAccount;
import com.eriksonwilliam.revolvingcredit.account.domain.Account;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Casca HTTP da consulta de conta: limite, saldo devedor, reservado e disponível. */
@RestController
class AccountController {

    private final FindAccount findAccount;

    AccountController(FindAccount findAccount) {
        this.findAccount = findAccount;
    }

    record AccountResponse(UUID customerId, String currency, BigDecimal totalLimit, BigDecimal outstandingBalance,
            BigDecimal reserved, BigDecimal available, Instant lastBilledCycleEnd) {

        static AccountResponse of(Account account) {
            return new AccountResponse(account.customerId(), account.totalLimit().currencyCode(),
                    account.totalLimit().amount(), account.outstandingBalance().amount(),
                    account.reserved().amount(), account.available().amount(),
                    account.lastBilledCycleEnd().orElse(null));
        }
    }

    @GetMapping("/accounts/{customerId}")
    AccountResponse find(@PathVariable UUID customerId) {
        return AccountResponse.of(findAccount.execute(customerId));
    }
}
