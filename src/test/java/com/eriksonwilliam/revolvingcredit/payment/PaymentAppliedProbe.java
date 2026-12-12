package com.eriksonwilliam.revolvingcredit.payment;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.modulith.events.ApplicationModuleListener;

/**
 * Simula um consumidor de outro módulo de {@link PaymentApplied}: listener
 * assíncrono e transacional, que é o que faz o registro de publicação existir.
 *
 * <p>O bean é um proxy: o estado só é acessível por métodos.
 */
public class PaymentAppliedProbe {

    private final List<PaymentApplied> received = new CopyOnWriteArrayList<>();

    @ApplicationModuleListener
    public void on(PaymentApplied event) {
        received.add(event);
    }

    public List<PaymentApplied> received() {
        return List.copyOf(received);
    }

    public void reset() {
        received.clear();
    }
}
