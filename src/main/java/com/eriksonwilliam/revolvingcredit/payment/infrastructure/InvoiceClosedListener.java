package com.eriksonwilliam.revolvingcredit.payment.infrastructure;

import com.eriksonwilliam.revolvingcredit.billing.InvoiceClosed;
import com.eriksonwilliam.revolvingcredit.payment.application.RegisterPayableInvoice;
import com.eriksonwilliam.revolvingcredit.payment.application.RegisterPayableInvoice.Outcome;
import com.eriksonwilliam.revolvingcredit.payment.application.RegisterPayableInvoiceCommand;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

    static final String REJECTED_METRIC = "credit.events.rejected";

    private static final Logger LOG = LoggerFactory.getLogger(InvoiceClosedListener.class);

    private final RegisterPayableInvoice registerPayableInvoice;
    private final Counter rejected;

    InvoiceClosedListener(RegisterPayableInvoice registerPayableInvoice, MeterRegistry meters) {
        this.registerPayableInvoice = registerPayableInvoice;
        this.rejected = Counter.builder(REJECTED_METRIC)
                .description("Entregas de evento recusadas na entrada e registradas para auditoria")
                .baseUnit("events")
                .tag("event_type", RegisterPayableInvoice.EVENT_TYPE)
                .register(meters);
    }

    /**
     * Evento recusado é problema de dado vindo de outro módulo, não falha deste:
     * WARN com tipo e id de origem, sem pilha. Cada entrega recusada conta uma vez,
     * inclusive a reentrega do mesmo evento.
     */
    @ApplicationModuleListener
    public void on(InvoiceClosed event) {
        var outcome = registerPayableInvoice.execute(new RegisterPayableInvoiceCommand(event.invoiceId(),
                event.customerId(), event.cycleEnd(), event.total(), event.purchaseCount(), event.occurredAt(),
                event.version()));
        if (outcome == Outcome.REJECTED) {
            rejected.increment();
            LOG.warn("Evento {} recusado e registrado para auditoria: invoiceId={}, version={}",
                    RegisterPayableInvoice.EVENT_TYPE, event.invoiceId(), event.version());
        }
    }
}
