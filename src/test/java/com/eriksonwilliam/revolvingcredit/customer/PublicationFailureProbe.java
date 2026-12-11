package com.eriksonwilliam.revolvingcredit.customer;

import org.springframework.context.event.EventListener;

/** Listener síncrono que, ligado, falha durante a publicação, dentro da transação do caso de uso. */
public class PublicationFailureProbe {

    public volatile boolean failing;

    @EventListener
    public void on(CustomerRegistered event) {
        if (failing) {
            throw new IllegalStateException("falha simulada durante a publicação");
        }
    }
}
