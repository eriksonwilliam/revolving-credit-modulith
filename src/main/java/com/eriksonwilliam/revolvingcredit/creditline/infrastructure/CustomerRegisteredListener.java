package com.eriksonwilliam.revolvingcredit.creditline.infrastructure;

import com.eriksonwilliam.revolvingcredit.creditline.application.OpenCreditLine;
import com.eriksonwilliam.revolvingcredit.customer.CustomerRegistered;
import org.springframework.modulith.events.ApplicationModuleListener;

/**
 * Adapter de entrada: traduz o evento público do {@code customer} para o caso de
 * uso. É o único ponto do módulo que conhece o {@code customer}.
 *
 * <p>{@code @ApplicationModuleListener} executa depois do commit do cadastro,
 * em outra thread e numa transação própria. A publicação só é marcada como
 * concluída se essa transação confirmar; se falhar, fica no registro para
 * reenvio. Reentregas são inofensivas porque {@link OpenCreditLine} é idempotente.
 */
class CustomerRegisteredListener {

    private final OpenCreditLine openCreditLine;

    CustomerRegisteredListener(OpenCreditLine openCreditLine) {
        this.openCreditLine = openCreditLine;
    }

    @ApplicationModuleListener
    public void on(CustomerRegistered event) {
        openCreditLine.execute(event.customerId());
    }
}
