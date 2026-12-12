package com.eriksonwilliam.revolvingcredit.customer.infrastructure;

import com.eriksonwilliam.revolvingcredit.customer.application.CreateCustomer;
import com.eriksonwilliam.revolvingcredit.customer.application.CustomerRepository;
import com.eriksonwilliam.revolvingcredit.customer.application.FindCustomer;
import com.eriksonwilliam.revolvingcredit.customer.domain.CustomerId;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Liga os casos de uso às implementações de infraestrutura. */
@Configuration(proxyBeanMethods = false)
class CustomerConfiguration {

    // TIMESTAMPTZ guarda microssegundos; relógio na mesma precisão evita que o
    // instante lido do banco difira do gravado.
    private static final Clock CLOCK = Clock.tick(Clock.systemUTC(), Duration.ofNanos(1_000));

    @Bean
    JdbcCustomerRepository customerRepository(JdbcClient jdbc) {
        return new JdbcCustomerRepository(jdbc);
    }

    @Bean
    CreateCustomer createCustomer(CustomerRepository repository, ApplicationEventPublisher events) {
        return new CreateCustomer(repository, () -> new CustomerId(UUID.randomUUID()), events, CLOCK);
    }

    @Bean
    FindCustomer findCustomer(CustomerRepository repository) {
        return new FindCustomer(repository);
    }
}
