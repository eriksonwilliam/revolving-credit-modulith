package com.eriksonwilliam.revolvingcredit.account.infrastructure;

import com.eriksonwilliam.revolvingcredit.account.application.AccountRepository;
import com.eriksonwilliam.revolvingcredit.account.application.ApplyPayment;
import com.eriksonwilliam.revolvingcredit.account.application.BillCycle;
import com.eriksonwilliam.revolvingcredit.account.application.FindAccount;
import com.eriksonwilliam.revolvingcredit.account.application.OpenAccount;
import com.eriksonwilliam.revolvingcredit.account.application.ReserveLimit;
import com.eriksonwilliam.revolvingcredit.account.domain.AccountId;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Liga os casos de uso às implementações de infraestrutura. */
@Configuration(proxyBeanMethods = false)
class AccountConfiguration {

    // TIMESTAMPTZ guarda microssegundos; relógio na mesma precisão evita que o
    // instante lido do banco difira do gravado.
    private static final Clock CLOCK = Clock.tick(Clock.systemUTC(), Duration.ofNanos(1_000));

    @Bean
    JdbcAccountRepository accountRepository(JdbcClient jdbc) {
        return new JdbcAccountRepository(jdbc);
    }

    @Bean
    OpenAccount openAccount(AccountRepository repository) {
        return new OpenAccount(repository, () -> new AccountId(UUID.randomUUID()), CLOCK);
    }

    /** Exposto como {@code AccountLimits}, a porta publicada do módulo. */
    @Bean
    ReserveLimit reserveLimit(AccountRepository repository) {
        return new ReserveLimit(repository, CLOCK);
    }

    /** Exposto como {@code AccountBilling}, a porta publicada de faturamento. */
    @Bean
    BillCycle billCycle(AccountRepository repository) {
        return new BillCycle(repository, CLOCK);
    }

    /** Exposto como {@code AccountPayments}, a porta publicada de baixa. */
    @Bean
    ApplyPayment applyPayment(AccountRepository repository) {
        return new ApplyPayment(repository, CLOCK);
    }

    @Bean
    FindAccount findAccount(AccountRepository repository) {
        return new FindAccount(repository);
    }

    @Bean
    CreditLimitApprovedListener creditLimitApprovedListener(OpenAccount openAccount) {
        return new CreditLimitApprovedListener(openAccount);
    }
}
