package com.eriksonwilliam.revolvingcredit.payment.application;

import com.eriksonwilliam.revolvingcredit.payment.domain.PayableInvoice;

/** Porta de persistência. Só as operações que os casos de uso usam. */
public interface PayableInvoiceRepository {

    /**
     * Grava a fatura a pagar se ainda não houver registro com o mesmo id de fatura.
     * Um registro existente nunca é alterado.
     *
     * @return {@code true} se gravou; {@code false} se já existia
     */
    boolean addIfAbsent(PayableInvoice invoice);
}
