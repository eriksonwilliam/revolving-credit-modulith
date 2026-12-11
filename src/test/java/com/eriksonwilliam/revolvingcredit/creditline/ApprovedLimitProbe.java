package com.eriksonwilliam.revolvingcredit.creditline;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.modulith.events.ApplicationModuleListener;

/**
 * Simula um consumidor de outro módulo de {@link CreditLimitApproved}: listener
 * assíncrono e transacional, que é o que faz o registro de publicação existir.
 *
 * <p>O bean é um proxy (por {@code @Async} e {@code @Transactional}): o estado
 * só é acessível por métodos, que o proxy delega ao objeto real.
 */
public class ApprovedLimitProbe {

    private final List<CreditLimitApproved> received = new CopyOnWriteArrayList<>();
    private volatile boolean failing;

    @ApplicationModuleListener
    public void on(CreditLimitApproved event) {
        if (failing) {
            throw new IllegalStateException("falha simulada do consumidor de CreditLimitApproved");
        }
        received.add(event);
    }

    public List<CreditLimitApproved> received() {
        return List.copyOf(received);
    }

    public void failing(boolean failing) {
        this.failing = failing;
    }

    public void reset() {
        received.clear();
        failing = false;
    }
}
