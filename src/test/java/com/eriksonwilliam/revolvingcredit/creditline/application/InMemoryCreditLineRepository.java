package com.eriksonwilliam.revolvingcredit.creditline.application;

import com.eriksonwilliam.revolvingcredit.creditline.domain.CreditLine;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Fake da porta com as mesmas regras do adapter: um cliente, uma linha; gravação
 * só se a versão lida ainda for a atual.
 */
class InMemoryCreditLineRepository implements CreditLineRepository {

    final Map<UUID, CreditLine> byCustomer = new LinkedHashMap<>();
    final Map<UUID, Long> versions = new LinkedHashMap<>();

    @Override
    public boolean addIfAbsent(CreditLine creditLine) {
        if (byCustomer.containsKey(creditLine.customerId())) {
            return false;
        }
        byCustomer.put(creditLine.customerId(), creditLine);
        versions.put(creditLine.customerId(), creditLine.version());
        return true;
    }

    @Override
    public Optional<CreditLine> findByCustomerId(UUID customerId) {
        return Optional.ofNullable(byCustomer.get(customerId)).map(line -> CreditLine.restore(
                line.id(), line.customerId(), line.status(), line.approvedLimit().orElse(null), line.createdAt(),
                line.updatedAt(), line.approvedAt().orElse(null), versions.get(customerId)));
    }

    @Override
    public void update(CreditLine creditLine) {
        long current = versions.get(creditLine.customerId());
        if (current != creditLine.version()) {
            throw new ConcurrentCreditLineUpdateException(creditLine.id().value());
        }
        byCustomer.put(creditLine.customerId(), creditLine);
        versions.put(creditLine.customerId(), current + 1);
    }
}
