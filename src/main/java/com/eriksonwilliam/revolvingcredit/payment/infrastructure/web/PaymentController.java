package com.eriksonwilliam.revolvingcredit.payment.infrastructure.web;

import com.eriksonwilliam.revolvingcredit.BusinessOperation;
import com.eriksonwilliam.revolvingcredit.BusinessOperation.Success;
import com.eriksonwilliam.revolvingcredit.OwnerAuthorization;
import com.eriksonwilliam.revolvingcredit.payment.application.FindPayableInvoice;
import com.eriksonwilliam.revolvingcredit.payment.application.PayableInvoiceNotFoundException;
import com.eriksonwilliam.revolvingcredit.payment.application.PaymentKeyConflictException;
import com.eriksonwilliam.revolvingcredit.payment.domain.InvalidPayableInvoiceException;
import com.eriksonwilliam.revolvingcredit.payment.domain.PaymentExceedsInvoiceBalanceException;
import com.eriksonwilliam.revolvingcredit.shared.CurrencyMismatchException;
import com.eriksonwilliam.revolvingcredit.shared.InvalidMoneyException;
import io.micrometer.observation.ObservationRegistry;
import com.eriksonwilliam.revolvingcredit.payment.application.PayInvoice;
import com.eriksonwilliam.revolvingcredit.payment.application.PayInvoiceCommand;
import com.eriksonwilliam.revolvingcredit.payment.application.PaymentResult;
import com.eriksonwilliam.revolvingcredit.payment.domain.PayableInvoice;
import com.eriksonwilliam.revolvingcredit.payment.domain.PayableInvoiceStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Casca HTTP do pagamento e da consulta da fatura a pagar.
 *
 * <p>O cabeçalho {@code Idempotency-Key} é obrigatório. Pagamento novo responde
 * 201; repetição com a mesma chave e os mesmos dados responde 200 com o
 * resultado original, sem baixar de novo.
 */
@RestController
class PaymentController {

    static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final PayInvoice payInvoice;
    private final FindPayableInvoice findPayableInvoice;
    private final OwnerAuthorization ownership;
    private final ObservationRegistry observations;

    PaymentController(PayInvoice payInvoice, FindPayableInvoice findPayableInvoice,
            OwnerAuthorization ownership, ObservationRegistry observations) {
        this.payInvoice = payInvoice;
        this.findPayableInvoice = findPayableInvoice;
        this.ownership = ownership;
        this.observations = observations;
    }

    record PayInvoiceRequest(UUID invoiceId, BigDecimal amount, String currency) {

        PayInvoiceRequest {
            Objects.requireNonNull(invoiceId, "invoiceId");
            Objects.requireNonNull(amount, "amount");
            Objects.requireNonNull(currency, "currency");
        }
    }

    record PaymentResponse(UUID paymentId, UUID invoiceId, String currency, BigDecimal amount, Instant paidAt,
            BigDecimal remaining, PayableInvoiceStatus status, boolean replayed) {

        static PaymentResponse of(PaymentResult result) {
            return new PaymentResponse(result.paymentId(), result.invoiceId(), result.amount().currencyCode(),
                    result.amount().amount(), result.paidAt(), result.remaining().amount(), result.status(),
                    result.replayed());
        }
    }

    record PayableInvoiceResponse(UUID invoiceId, UUID customerId, Instant cycleEnd, String currency,
            BigDecimal amountDue, BigDecimal amountPaid, BigDecimal remaining, PayableInvoiceStatus status) {

        static PayableInvoiceResponse of(PayableInvoice invoice) {
            return new PayableInvoiceResponse(invoice.invoiceId(), invoice.customerId(), invoice.cycleEnd(),
                    invoice.amountDue().currencyCode(), invoice.amountDue().amount(), invoice.amountPaid().amount(),
                    invoice.remaining().amount(), invoice.status());
        }
    }

    @PostMapping("/payments")
    ResponseEntity<PaymentResponse> pay(@AuthenticationPrincipal Jwt jwt,
            @RequestHeader(IDEMPOTENCY_KEY) UUID idempotencyKey,
            @RequestBody PayInvoiceRequest request) {
        var command = new PayInvoiceCommand(idempotencyKey, request.invoiceId(), request.amount(), request.currency());
        // A repetição com a mesma chave é "replayed": duplicado reconhecido, sem nova baixa.
        var result = BusinessOperation.named(observations, "credit.payments", "payment apply")
                .id("invoice.id", request.invoiceId())
                .id("idempotency_key", idempotencyKey)
                .invalidInput(InvalidMoneyException.class, InvalidPayableInvoiceException.class)
                .refusal(PaymentKeyConflictException.class, "key_conflict")
                .refusal(PayableInvoiceNotFoundException.class, "invoice_not_found")
                .refusal(PaymentExceedsInvoiceBalanceException.class, "exceeds_invoice_balance")
                .refusal(CurrencyMismatchException.class, "currency_mismatch")
                .observe(() -> {
                    requireOwner(request.invoiceId(), jwt.getSubject());
                    return payInvoice.execute(command);
                }, paid -> Success.of(paid.replayed() ? "replayed" : "applied")
                        .withId("payment.id", paid.paymentId()));
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(PaymentResponse.of(result));
    }

    @GetMapping("/payable-invoices/{invoiceId}")
    PayableInvoiceResponse find(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID invoiceId) {
        var invoice = findPayableInvoice.execute(invoiceId);
        if (!ownership.owns(invoice.customerId(), jwt.getSubject())) {
            throw new PayableInvoiceNotFoundException(invoiceId);
        }
        return PayableInvoiceResponse.of(invoice);
    }

    private void requireOwner(UUID invoiceId, String ownerSubject) {
        var invoice = findPayableInvoice.execute(invoiceId);
        if (!ownership.owns(invoice.customerId(), ownerSubject)) {
            throw new PayableInvoiceNotFoundException(invoiceId);
        }
    }
}
