package com.eriksonwilliam.revolvingcredit.payment.application;

import com.eriksonwilliam.revolvingcredit.payment.domain.PayableInvoice;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;

/** Caso de uso: consultar a fatura a pagar, sem bloqueá-la. */
public class FindPayableInvoice {

    private final PayableInvoiceRepository repository;

    public FindPayableInvoice(PayableInvoiceRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public PayableInvoice execute(UUID invoiceId) {
        return repository.findById(invoiceId).orElseThrow(() -> new PayableInvoiceNotFoundException(invoiceId));
    }
}
