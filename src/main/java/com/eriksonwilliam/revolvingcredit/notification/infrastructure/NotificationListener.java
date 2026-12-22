package com.eriksonwilliam.revolvingcredit.notification.infrastructure;

import com.eriksonwilliam.revolvingcredit.billing.InvoiceClosedV1Payload;
import com.eriksonwilliam.revolvingcredit.creditline.CreditLimitApproved;
import com.eriksonwilliam.revolvingcredit.notification.application.RecordNotification;
import com.eriksonwilliam.revolvingcredit.notification.application.RecordNotificationCommand;
import com.eriksonwilliam.revolvingcredit.notification.domain.NotificationKind;
import com.eriksonwilliam.revolvingcredit.payment.PaymentApplied;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.annotation.RetryableTopic;
import org.springframework.modulith.events.ApplicationModuleListener;

/**
 * Adapter de entrada: traduz os eventos públicos dos outros módulos para o caso
 * de uso. É o único ponto do módulo que conhece outros módulos, e só pelos
 * eventos do pacote raiz.
 *
 * <p>Os eventos internos são processados depois do commit da origem. A versão
 * do evento é só registrada, porque a notificação usa apenas identificadores e
 * instantes, que as versões futuras mantêm por serem aditivas. {@code InvoiceClosed}
 * chega pelo grupo Kafka deste módulo.
 */
class NotificationListener {

    private final RecordNotification recordNotification;

    NotificationListener(RecordNotification recordNotification) {
        this.recordNotification = recordNotification;
    }

    @ApplicationModuleListener
    public void on(CreditLimitApproved event) {
        recordNotification.execute(new RecordNotificationCommand(NotificationKind.CREDIT_LIMIT_APPROVED,
                event.creditLineId(), event.customerId(), event.version(), event.occurredAt()));
    }

    @RetryableTopic(attempts = "4", retryTopicSuffix = ".notification.retry",
            dltTopicSuffix = ".notification.DLT")
    @KafkaListener(topics = "invoice-closed.v1", groupId = "notification")
    public void on(InvoiceClosedV1Payload event) {
        recordNotification.execute(new RecordNotificationCommand(NotificationKind.INVOICE_CLOSED,
                event.invoiceId(), event.customerId(), event.version(), event.occurredAt()));
    }

    @ApplicationModuleListener
    public void on(PaymentApplied event) {
        recordNotification.execute(new RecordNotificationCommand(NotificationKind.PAYMENT_APPLIED,
                event.paymentId(), event.customerId(), event.version(), event.occurredAt()));
    }
}
