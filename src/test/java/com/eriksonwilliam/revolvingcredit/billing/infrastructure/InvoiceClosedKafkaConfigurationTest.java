package com.eriksonwilliam.revolvingcredit.billing.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.modulith.events.AbandonPolicy.Decision.ABANDON;
import static org.springframework.modulith.events.AbandonPolicy.Decision.DEFAULT;

import com.eriksonwilliam.revolvingcredit.billing.InvoiceClosed;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.events.EventPublication;

class InvoiceClosedKafkaConfigurationTest {

    private final InvoiceClosedKafkaConfiguration configuration = new InvoiceClosedKafkaConfiguration();

    @Test
    void abandonsInvoiceClosedAfterFiveCompletionAttemptsOnly() {
        var publication = mock(EventPublication.class);
        when(publication.getEvent()).thenReturn(new InvoiceClosed(UUID.randomUUID(), UUID.randomUUID(),
                Instant.EPOCH, Money.zero(java.util.Currency.getInstance("BRL")), 0, Instant.EPOCH));
        when(publication.getCompletionAttempts()).thenReturn(4, 5);
        var policy = configuration.invoiceClosedExternalizationAbandonPolicy();

        assertThat(policy.shouldAbandon(publication)).isEqualTo(DEFAULT);
        assertThat(policy.shouldAbandon(publication)).isEqualTo(ABANDON);

        when(publication.getEvent()).thenReturn(new Object());
        when(publication.getCompletionAttempts()).thenReturn(5);
        assertThat(policy.shouldAbandon(publication)).isEqualTo(DEFAULT);
    }
}
