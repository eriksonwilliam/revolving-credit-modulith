package com.eriksonwilliam.revolvingcredit.billing.application;

import com.eriksonwilliam.revolvingcredit.billing.domain.Invoice;
import com.eriksonwilliam.revolvingcredit.billing.domain.InvoiceId;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Fake da porta com a mesma unicidade da tabela: uma fatura por (cliente, corte). */
class InMemoryInvoiceRepository implements InvoiceRepository {

    record Cycle(UUID customerId, Instant cycleEnd) {
    }

    final Map<Cycle, InvoiceId> claimed = new LinkedHashMap<>();
    final Map<Cycle, Invoice> completed = new LinkedHashMap<>();

    @Override
    public boolean claimCycle(InvoiceId id, UUID customerId, Instant cycleEnd, Instant closedAt) {
        return claimed.putIfAbsent(new Cycle(customerId, cycleEnd), id) == null;
    }

    @Override
    public void complete(Invoice invoice) {
        completed.put(new Cycle(invoice.customerId(), invoice.cycleEnd()), invoice);
    }

    @Override
    public Optional<Invoice> findByCycle(UUID customerId, Instant cycleEnd) {
        return Optional.ofNullable(completed.get(new Cycle(customerId, cycleEnd)));
    }
}
