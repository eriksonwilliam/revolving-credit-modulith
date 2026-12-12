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
 * Evento inválido não grava a fatura: o caso de uso guarda a recusa em
 * {@code payment_rejected_event} e a publicação conclui, em vez de ficar
 * falhando a cada reenvio. Exceção aqui é só falha transitória.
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
