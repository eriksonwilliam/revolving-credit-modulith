package com.eriksonwilliam.revolvingcredit.account.infrastructure.web;

import com.eriksonwilliam.revolvingcredit.OwnerAuthorization;
import com.eriksonwilliam.revolvingcredit.account.AccountNotFoundException;
import com.eriksonwilliam.revolvingcredit.account.application.FindAccount;
import com.eriksonwilliam.revolvingcredit.account.domain.Account;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Casca HTTP da consulta de conta: limite, saldo devedor, reservado e disponível. */
@RestController
class AccountController {

    private final FindAccount findAccount;
    private final OwnerAuthorization ownership;

    AccountController(FindAccount findAccount, OwnerAuthorization ownership) {
        this.findAccount = findAccount;
        this.ownership = ownership;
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
    AccountResponse find(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID customerId) {
        if (!ownership.owns(customerId, jwt.getSubject())) {
            throw new AccountNotFoundException(customerId);
        }
        return AccountResponse.of(findAccount.execute(customerId));
    }
}
