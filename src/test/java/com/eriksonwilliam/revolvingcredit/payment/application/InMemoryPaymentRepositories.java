package com.eriksonwilliam.revolvingcredit.payment.application;

import com.eriksonwilliam.revolvingcredit.payment.domain.InvoicePayment;
import com.eriksonwilliam.revolvingcredit.payment.domain.PayableInvoice;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Fakes das portas com as mesmas unicidades das tabelas. */
class InMemoryPaymentRepositories implements PayableInvoiceRepository, InvoicePaymentRepository,
        RejectedEventRepository {

    final Map<UUID, PayableInvoice> invoices = new LinkedHashMap<>();
    final Map<UUID, InvoicePayment> paymentsByKey = new LinkedHashMap<>();
    final List<RejectedEvent> rejected = new ArrayList<>();

    @Override
    public boolean addIfAbsent(PayableInvoice invoice) {
        return invoices.putIfAbsent(invoice.invoiceId(), invoice) == null;
    }

    @Override
    public Optional<PayableInvoice> findById(UUID invoiceId) {
        return lockById(invoiceId);
    }

    @Override
    public Optional<PayableInvoice> lockById(UUID invoiceId) {
        return Optional.ofNullable(invoices.get(invoiceId)).map(invoice -> PayableInvoice.restore(
                invoice.invoiceId(), invoice.customerId(), invoice.cycleEnd(), invoice.amountDue(),
                invoice.purchaseCount(), invoice.closedAt(), invoice.registeredAt(), invoice.amountPaid()));
    }

    @Override
    public void update(PayableInvoice invoice) {
        invoices.put(invoice.invoiceId(), invoice);
    }

    @Override
    public boolean claimKey(InvoicePayment payment) {
        return paymentsByKey.putIfAbsent(payment.idempotencyKey(), payment) == null;
    }

    @Override
    public Optional<InvoicePayment> findByKey(UUID idempotencyKey) {
        return Optional.ofNullable(paymentsByKey.get(idempotencyKey));
    }

    @Override
    public void record(RejectedEvent event) {
        rejected.add(event);
    }
}
