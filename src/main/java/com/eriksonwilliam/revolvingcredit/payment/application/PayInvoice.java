package com.eriksonwilliam.revolvingcredit.payment.application;

import com.eriksonwilliam.revolvingcredit.account.AccountPayments;
import com.eriksonwilliam.revolvingcredit.account.BalancePayment;
import com.eriksonwilliam.revolvingcredit.payment.PaymentApplied;
import com.eriksonwilliam.revolvingcredit.payment.domain.InvoicePayment;
import com.eriksonwilliam.revolvingcredit.payment.domain.PayableInvoice;
import com.eriksonwilliam.revolvingcredit.payment.domain.PayableInvoiceStatus;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.time.Clock;
import java.util.Objects;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Transactional;

/**
 * Caso de uso: pagar total ou parcialmente uma fatura a pagar.
 *
 * <p>Tudo numa transação: reserva da chave de idempotência, pagamento sobre a
 * fatura, baixa no saldo devedor da conta (que libera o mesmo valor no
 * disponível) e publicação de {@link PaymentApplied}. Se qualquer passo falhar,
 * nada fica.
 *
 * <p>Idempotência pela chave de quem paga, com unicidade no banco: a mesma
 * chave com a mesma fatura e o mesmo valor devolve o pagamento original sem
 * baixar de novo; com outros dados é recusada. Dois pedidos simultâneos com a
 * mesma chave são serializados pela unicidade: o segundo espera o primeiro.
 *
 * <p>Ordem dos locks, sempre a mesma: chave do pagamento, linha da fatura a
 * pagar, linha da conta. O fechamento toma chave da fatura e linha da conta; a
 * compra, só a linha da conta. Não há ciclo de espera.
 */
public class PayInvoice {

    private final InvoicePaymentRepository payments;
    private final PayableInvoiceRepository invoices;
    private final PaymentIdGenerator ids;
    private final AccountPayments accountPayments;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public PayInvoice(InvoicePaymentRepository payments, PayableInvoiceRepository invoices, PaymentIdGenerator ids,
            AccountPayments accountPayments, ApplicationEventPublisher events, Clock clock) {
        this.payments = payments;
        this.invoices = invoices;
        this.ids = ids;
        this.accountPayments = accountPayments;
        this.events = events;
        this.clock = clock;
    }

    /**
     * @throws com.eriksonwilliam.revolvingcredit.shared.InvalidMoneyException se o valor tiver mais de 2 casas,
     *         estiver fora do teto de entrada ou a moeda não for ISO 4217
     * @throws PaymentKeyConflictException se a chave já foi usada com outra fatura ou outro valor
     * @throws PayableInvoiceNotFoundException se a fatura a pagar não existir
     * @throws com.eriksonwilliam.revolvingcredit.payment.domain.PaymentExceedsInvoiceBalanceException se o valor
     *         for maior que o saldo da fatura
     */
    @Transactional
    public PaymentResult execute(PayInvoiceCommand command) {
        Objects.requireNonNull(command.idempotencyKey(), "idempotencyKey");
        Objects.requireNonNull(command.invoiceId(), "invoiceId");
        var amount = Money.ofExact(command.amount(), command.currency());
        var now = clock.instant();

        var requested = new InvoicePayment(ids.next(), command.idempotencyKey(), command.invoiceId(), amount, now);
        if (!payments.claimKey(requested)) {
            return replay(command, amount);
        }

        var invoice = invoices.lockById(command.invoiceId())
                .orElseThrow(() -> new PayableInvoiceNotFoundException(command.invoiceId()));
        var payment = invoice.pay(requested.id(), requested.idempotencyKey(), amount, now);
        accountPayments.applyPayment(new BalancePayment(payment.id(), invoice.customerId(), amount));
        invoices.update(invoice);

        var status = invoice.status();
        events.publishEvent(new PaymentApplied(payment.id(), invoice.invoiceId(), invoice.customerId(), amount,
                invoice.remaining(), status == PayableInvoiceStatus.PAID, now));
        return result(payment, invoice, false);
    }

    private PaymentResult replay(PayInvoiceCommand command, Money amount) {
        var original = payments.findByKey(command.idempotencyKey()).orElseThrow();
        if (!original.sameRequestAs(command.invoiceId(), amount)) {
            throw new PaymentKeyConflictException(command.idempotencyKey());
        }
        var invoice = invoices.lockById(original.invoiceId()).orElseThrow();
        return result(original, invoice, true);
    }

    private static PaymentResult result(InvoicePayment payment, PayableInvoice invoice, boolean replayed) {
        return new PaymentResult(payment.id(), payment.invoiceId(), payment.amount(), payment.paidAt(),
                invoice.remaining(), invoice.status(), replayed);
    }
}
