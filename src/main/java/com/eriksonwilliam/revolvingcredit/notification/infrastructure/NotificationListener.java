package com.eriksonwilliam.revolvingcredit.notification.infrastructure;

import com.eriksonwilliam.revolvingcredit.billing.InvoiceClosed;
import com.eriksonwilliam.revolvingcredit.creditline.CreditLimitApproved;
import com.eriksonwilliam.revolvingcredit.notification.application.RecordNotification;
import com.eriksonwilliam.revolvingcredit.notification.application.RecordNotificationCommand;
import com.eriksonwilliam.revolvingcredit.notification.domain.NotificationKind;
import com.eriksonwilliam.revolvingcredit.payment.PaymentApplied;
import org.springframework.modulith.events.ApplicationModuleListener;

/**
 * Adapter de entrada: traduz os eventos públicos dos outros módulos para o caso
 * de uso. É o único ponto do módulo que conhece outros módulos, e só pelos
 * eventos do pacote raiz.
 *
 * <p>Cada método é um consumidor próprio no Event Publication Registry: roda
 * depois do commit da origem, em outra thread e transação própria. A versão do
 * evento é só registrada, porque a notificação usa apenas identificadores e
 * instantes, que as versões futuras mantêm por serem aditivas.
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

    @ApplicationModuleListener
    public void on(InvoiceClosed event) {
        recordNotification.execute(new RecordNotificationCommand(NotificationKind.INVOICE_CLOSED,
                event.invoiceId(), event.customerId(), event.version(), event.occurredAt()));
    }

    @ApplicationModuleListener
    public void on(PaymentApplied event) {
        recordNotification.execute(new RecordNotificationCommand(NotificationKind.PAYMENT_APPLIED,
                event.paymentId(), event.customerId(), event.version(), event.occurredAt()));
    }
}
