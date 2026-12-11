package com.eriksonwilliam.revolvingcredit.customer;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.modulith.events.ApplicationModuleListener;

/**
 * Simula um consumidor de outro módulo (como o futuro creditline): listener
 * assíncrono e transacional, que é o que faz o registro de publicação existir.
 *
 * <p>O bean é um proxy (por {@code @Async} e {@code @Transactional}): o estado
 * só é acessível por métodos, que o proxy delega ao objeto real.
 */
public class ConsumerProbe {

    private final Set<UUID> received = ConcurrentHashMap.newKeySet();
    private volatile boolean failing;

    @ApplicationModuleListener
    public void on(CustomerRegistered event) {
        if (failing) {
            throw new IllegalStateException("falha simulada do consumidor");
        }
        received.add(event.customerId());
    }

    public boolean hasReceived(UUID customerId) {
        return received.contains(customerId);
    }

    public boolean receivedNothing() {
        return received.isEmpty();
    }

    public void failing(boolean failing) {
        this.failing = failing;
    }

    public void reset() {
        received.clear();
        failing = false;
    }
}
