package com.eriksonwilliam.revolvingcredit.payment.infrastructure;

import com.eriksonwilliam.revolvingcredit.billing.InvoiceClosedV1Payload;
import com.eriksonwilliam.revolvingcredit.payment.application.RegisterPayableInvoice;
import com.eriksonwilliam.revolvingcredit.payment.application.RegisterPayableInvoice.Outcome;
import com.eriksonwilliam.revolvingcredit.payment.application.RegisterPayableInvoiceCommand;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.annotation.RetryableTopic;

/**
 * Adapter de entrada: traduz o evento público do {@code billing} para o caso de
 * uso. É o único ponto do módulo que conhece o {@code billing}.
 *
 * <p>Consome do grupo {@code payment} depois da publicação de {@code InvoiceClosed}.
 * Evento inválido não grava a fatura: o caso de uso guarda a recusa em
 * {@code payment_rejected_event} e o offset conclui, em vez de ficar falhando a
 * cada reentrega. Falhas de processamento passam por retry limitado e depois
 * seguem para o tópico de mortos do grupo.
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
    @RetryableTopic(attempts = "4", retryTopicSuffix = ".payment.retry", dltTopicSuffix = ".payment.DLT")
    @KafkaListener(topics = "invoice-closed.v1", groupId = "payment")
    public void on(InvoiceClosedV1Payload event) {
        var outcome = registerPayableInvoice.execute(new RegisterPayableInvoiceCommand(event.invoiceId(),
                event.customerId(), event.cycleEnd(),
                Money.ofExact(event.total().amount(), event.total().currency()), event.purchaseCount(),
                event.occurredAt(), event.version()));
        if (outcome == Outcome.REJECTED) {
            rejected.increment();
            LOG.warn("Evento {} recusado e registrado para auditoria: invoiceId={}, version={}",
                    RegisterPayableInvoice.EVENT_TYPE, event.invoiceId(), event.version());
        }
    }
}
