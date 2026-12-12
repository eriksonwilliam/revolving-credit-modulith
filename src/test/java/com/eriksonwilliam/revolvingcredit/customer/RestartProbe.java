package com.eriksonwilliam.revolvingcredit.customer;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.modulith.events.ApplicationModuleListener;

/**
 * Consumidor usado entre reinicializações: o estado é estático porque cada
 * reinício cria um contexto novo, e o identificador do listener precisa ser o
 * mesmo para que o registro reencontre a publicação pendente.
 */
public class RestartProbe {

    static final Set<UUID> RECEIVED = ConcurrentHashMap.newKeySet();
    static volatile boolean failing;

    @ApplicationModuleListener
    public void on(CustomerRegistered event) {
        if (failing) {
            throw new IllegalStateException("falha simulada antes da reinicialização");
        }
        RECEIVED.add(event.customerId());
    }
}
