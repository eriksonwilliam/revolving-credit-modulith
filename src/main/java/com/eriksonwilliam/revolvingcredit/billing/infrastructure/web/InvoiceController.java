package com.eriksonwilliam.revolvingcredit.billing.infrastructure.web;

import com.eriksonwilliam.revolvingcredit.billing.application.CloseInvoice;
import com.eriksonwilliam.revolvingcredit.billing.domain.Invoice;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Casca HTTP do fechamento de fatura. O fechamento é idempotente pelo ciclo:
 * repetir o mesmo corte devolve a mesma fatura, por isso a resposta é sempre 200.
 */
@RestController
@RequestMapping("/invoices")
class InvoiceController {

    private final CloseInvoice closeInvoice;

    InvoiceController(CloseInvoice closeInvoice) {
        this.closeInvoice = closeInvoice;
    }

    record CloseInvoiceRequest(UUID customerId, Instant cycleEnd) {

        CloseInvoiceRequest {
            Objects.requireNonNull(customerId, "customerId");
            Objects.requireNonNull(cycleEnd, "cycleEnd");
        }
    }

    record InvoiceResponse(UUID invoiceId, UUID customerId, Instant cycleEnd, String currency, BigDecimal total,
            int purchaseCount, Instant closedAt) {

        static InvoiceResponse of(Invoice invoice) {
            return new InvoiceResponse(invoice.id().value(), invoice.customerId(), invoice.cycleEnd(),
                    invoice.total().currencyCode(), invoice.total().amount(), invoice.purchaseCount(),
                    invoice.closedAt());
        }
    }

    @PostMapping
    InvoiceResponse close(@RequestBody CloseInvoiceRequest request) {
        return InvoiceResponse.of(closeInvoice.execute(request.customerId(), request.cycleEnd()));
    }
}
