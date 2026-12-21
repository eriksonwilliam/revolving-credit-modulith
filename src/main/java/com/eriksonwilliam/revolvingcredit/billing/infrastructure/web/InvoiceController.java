package com.eriksonwilliam.revolvingcredit.billing.infrastructure.web;

import com.eriksonwilliam.revolvingcredit.BusinessOperation;
import com.eriksonwilliam.revolvingcredit.BusinessOperation.Success;
import com.eriksonwilliam.revolvingcredit.OwnerAuthorization;
import com.eriksonwilliam.revolvingcredit.billing.application.CloseInvoice;
import com.eriksonwilliam.revolvingcredit.billing.application.InvoiceClosingRefusedException;
import io.micrometer.observation.ObservationRegistry;
import com.eriksonwilliam.revolvingcredit.billing.domain.Invoice;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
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
    private final OwnerAuthorization ownership;
    private final ObservationRegistry observations;

    InvoiceController(CloseInvoice closeInvoice, OwnerAuthorization ownership, ObservationRegistry observations) {
        this.closeInvoice = closeInvoice;
        this.ownership = ownership;
        this.observations = observations;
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
    InvoiceResponse close(@AuthenticationPrincipal Jwt jwt, @RequestBody CloseInvoiceRequest request) {
        // Fechamento repetido do mesmo ciclo é "already_closed": não conta como fatura fechada.
        var closing = BusinessOperation.named(observations, "credit.invoice.closings", "invoice close")
                .id("customer.id", request.customerId())
                .refusal(InvoiceClosingRefusedException.class, InvoiceClosingRefusedException::reason)
                .observe(() -> {
                    if (!ownership.owns(request.customerId(), jwt.getSubject())) {
                        throw new InvoiceClosingRefusedException(
                                InvoiceClosingRefusedException.Reason.ACCOUNT_NOT_FOUND, null);
                    }
                    return closeInvoice.close(request.customerId(), request.cycleEnd());
                }, result -> Success.of(result.created() ? "closed" : "already_closed")
                        .withId("invoice.id", result.invoice().id().value()));
        return InvoiceResponse.of(closing.invoice());
    }
}
