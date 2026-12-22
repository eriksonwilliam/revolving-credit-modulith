package com.eriksonwilliam.revolvingcredit.billing.infrastructure;

import static org.springframework.modulith.events.AbandonPolicy.Decision.ABANDON;
import static org.springframework.modulith.events.AbandonPolicy.Decision.DEFAULT;

import com.eriksonwilliam.revolvingcredit.billing.InvoiceClosed;
import com.eriksonwilliam.revolvingcredit.billing.InvoiceClosedV1Payload;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.modulith.events.AbandonPolicy;
import org.springframework.modulith.events.EventExternalizationConfiguration;

@Configuration(proxyBeanMethods = false)
class InvoiceClosedKafkaConfiguration {

    private static final int MAX_EXTERNALIZATION_ATTEMPTS = 5;

    @Bean
    EventExternalizationConfiguration invoiceClosedExternalization() {
        return EventExternalizationConfiguration.externalizing()
                .select(EventExternalizationConfiguration.annotatedAsExternalized())
                .mapping(InvoiceClosed.class, InvoiceClosedV1Payload::from)
                .build();
    }

    @Bean
    AbandonPolicy invoiceClosedExternalizationAbandonPolicy() {
        return publication -> publication.getEvent() instanceof InvoiceClosed
                && publication.getCompletionAttempts() >= MAX_EXTERNALIZATION_ATTEMPTS
                        ? ABANDON
                        : DEFAULT;
    }
}
