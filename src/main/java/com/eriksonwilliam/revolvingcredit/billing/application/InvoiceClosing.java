package com.eriksonwilliam.revolvingcredit.billing.application;

import com.eriksonwilliam.revolvingcredit.billing.domain.Invoice;
import java.util.Objects;

/**
 * Resultado de um fechamento.
 *
 * @param invoice a fatura do ciclo
 * @param created {@code true} se foi fechada agora; {@code false} se o ciclo já estava fechado
 */
public record InvoiceClosing(Invoice invoice, boolean created) {

    public InvoiceClosing {
        Objects.requireNonNull(invoice, "invoice");
    }
}
