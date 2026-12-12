package com.eriksonwilliam.revolvingcredit.creditline.infrastructure;

import com.eriksonwilliam.revolvingcredit.creditline.application.ApproveCreditLimit;
import com.eriksonwilliam.revolvingcredit.creditline.application.CreditLineRepository;
import com.eriksonwilliam.revolvingcredit.creditline.application.OpenCreditLine;
import com.eriksonwilliam.revolvingcredit.creditline.domain.CreditLineId;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Liga os casos de uso às implementações de infraestrutura. */
@Configuration(proxyBeanMethods = false)
class CreditLineConfiguration {

    // TIMESTAMPTZ guarda microssegundos; relógio na mesma precisão evita que o
    // instante lido do banco difira do gravado.
    private static final Clock CLOCK = Clock.tick(Clock.systemUTC(), Duration.ofNanos(1_000));

    @Bean
    JdbcCreditLineRepository creditLineRepository(JdbcClient jdbc) {
        return new JdbcCreditLineRepository(jdbc);
    }

    @Bean
    OpenCreditLine openCreditLine(CreditLineRepository repository) {
        return new OpenCreditLine(repository, () -> new CreditLineId(UUID.randomUUID()), CLOCK);
    }

    @Bean
    ApproveCreditLimit approveCreditLimit(CreditLineRepository repository, ApplicationEventPublisher events) {
        return new ApproveCreditLimit(repository, events, CLOCK);
    }

    @Bean
    CustomerRegisteredListener customerRegisteredListener(OpenCreditLine openCreditLine) {
        return new CustomerRegisteredListener(openCreditLine);
    }
}
