package com.eriksonwilliam.revolvingcredit.payment.infrastructure;

import com.eriksonwilliam.revolvingcredit.billing.InvoiceClosed;
import com.eriksonwilliam.revolvingcredit.payment.application.RegisterPayableInvoice;
import com.eriksonwilliam.revolvingcredit.payment.application.RegisterPayableInvoiceCommand;
import org.springframework.modulith.events.ApplicationModuleListener;

/**
 * Adapter de entrada: traduz o evento público do {@code billing} para o caso de
 * uso. É o único ponto do módulo que conhece o {@code billing}.
 *
 * <p>Roda depois do commit do fechamento, em outra thread e transação própria.
 * Evento inválido faz o caso de uso lançar exceção: nada é gravado e a
 * publicação fica {@code FAILED} no registro, visível para inspeção.
 */
class InvoiceClosedListener {

    private final RegisterPayableInvoice registerPayableInvoice;

    InvoiceClosedListener(RegisterPayableInvoice registerPayableInvoice) {
        this.registerPayableInvoice = registerPayableInvoice;
    }

    @ApplicationModuleListener
    public void on(InvoiceClosed event) {
        registerPayableInvoice.execute(new RegisterPayableInvoiceCommand(event.invoiceId(), event.customerId(),
                event.cycleEnd(), event.total(), event.purchaseCount(), event.occurredAt(), event.version()));
    }
}
