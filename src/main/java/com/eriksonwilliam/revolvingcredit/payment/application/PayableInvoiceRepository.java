package com.eriksonwilliam.revolvingcredit.payment.application;

import com.eriksonwilliam.revolvingcredit.payment.domain.PayableInvoice;
import java.util.Optional;
import java.util.UUID;

/** Porta de persistência da fatura a pagar. Só as operações que os casos de uso usam. */
public interface PayableInvoiceRepository {

    /**
     * Grava a fatura a pagar se ainda não houver registro com o mesmo id de fatura.
     * Um registro existente nunca é alterado.
     *
     * @return {@code true} se gravou; {@code false} se já existia
     */
    boolean addIfAbsent(PayableInvoice invoice);

    /**
     * Lê a fatura a pagar e a mantém bloqueada até o fim da transação corrente,
     * para que pagamentos concorrentes da mesma fatura sejam serializados.
     */
    Optional<PayableInvoice> lockById(UUID invoiceId);

    /** Lê a fatura a pagar sem bloqueá-la; só para consulta. */
    Optional<PayableInvoice> findById(UUID invoiceId);

    /** Grava o valor pago de uma fatura lida com {@link #lockById}. */
    void update(PayableInvoice invoice);
}
