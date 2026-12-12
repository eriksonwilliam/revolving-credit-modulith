package com.eriksonwilliam.revolvingcredit.billing.infrastructure;

import com.eriksonwilliam.revolvingcredit.account.AccountBilling;
import com.eriksonwilliam.revolvingcredit.billing.application.CloseInvoice;
import com.eriksonwilliam.revolvingcredit.billing.application.InvoiceRepository;
import com.eriksonwilliam.revolvingcredit.billing.domain.InvoiceId;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Liga os casos de uso às implementações de infraestrutura. */
@Configuration(proxyBeanMethods = false)
class BillingConfiguration {

    // TIMESTAMPTZ guarda microssegundos; relógio na mesma precisão evita que o
    // instante lido do banco difira do gravado.
    private static final Clock CLOCK = Clock.tick(Clock.systemUTC(), Duration.ofNanos(1_000));

    @Bean
    JdbcInvoiceRepository invoiceRepository(JdbcClient jdbc) {
        return new JdbcInvoiceRepository(jdbc);
    }

    @Bean
    CloseInvoice closeInvoice(InvoiceRepository repository, AccountBilling accountBilling,
            ApplicationEventPublisher events) {
        return new CloseInvoice(repository, () -> new InvoiceId(UUID.randomUUID()), accountBilling, events, CLOCK);
    }
}
