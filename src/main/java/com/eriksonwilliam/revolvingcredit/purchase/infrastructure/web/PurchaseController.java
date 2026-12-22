package com.eriksonwilliam.revolvingcredit.purchase.infrastructure.web;

import com.eriksonwilliam.revolvingcredit.BusinessOperation;
import com.eriksonwilliam.revolvingcredit.BusinessOperation.Success;
import com.eriksonwilliam.revolvingcredit.OwnerAuthorization;
import com.eriksonwilliam.revolvingcredit.purchase.application.AuthorizePurchase;
import com.eriksonwilliam.revolvingcredit.purchase.application.AuthorizePurchaseCommand;
import com.eriksonwilliam.revolvingcredit.purchase.application.PurchaseKeyConflictException;
import com.eriksonwilliam.revolvingcredit.purchase.application.PurchaseRefusedException;
import com.eriksonwilliam.revolvingcredit.purchase.domain.InvalidPurchaseDataException;
import com.eriksonwilliam.revolvingcredit.shared.InvalidMoneyException;
import io.micrometer.observation.ObservationRegistry;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Casca HTTP da autorização de compra. */
@RestController
@RequestMapping("/purchases")
class PurchaseController {

    static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final AuthorizePurchase authorizePurchase;
    private final OwnerAuthorization ownership;
    private final ObservationRegistry observations;

    PurchaseController(AuthorizePurchase authorizePurchase, OwnerAuthorization ownership,
            ObservationRegistry observations) {
        this.authorizePurchase = authorizePurchase;
        this.ownership = ownership;
        this.observations = observations;
    }

    record AuthorizePurchaseRequest(UUID customerId, BigDecimal amount, String currency) {

        AuthorizePurchaseRequest {
            Objects.requireNonNull(customerId, "customerId");
            Objects.requireNonNull(amount, "amount");
            Objects.requireNonNull(currency, "currency");
        }
    }

    record PurchaseAuthorizedResponse(UUID purchaseId) {
    }

    @PostMapping
    ResponseEntity<PurchaseAuthorizedResponse> authorize(@AuthenticationPrincipal Jwt jwt,
            @RequestHeader(IDEMPOTENCY_KEY) UUID idempotencyKey, @RequestBody AuthorizePurchaseRequest request) {
        var command = new AuthorizePurchaseCommand(jwt.getSubject(), idempotencyKey, request.customerId(),
                request.amount(), request.currency());
        var result = BusinessOperation.named(observations, "credit.purchases", "purchase authorize")
                .id("customer.id", request.customerId())
                .id("idempotency_key", idempotencyKey)
                .invalidInput(InvalidMoneyException.class, InvalidPurchaseDataException.class)
                .refusal(PurchaseRefusedException.class, PurchaseRefusedException::reason)
                .refusal(PurchaseKeyConflictException.class, "key_conflict")
                .observe(() -> {
                    if (!ownership.owns(request.customerId(), jwt.getSubject())) {
                        throw new PurchaseRefusedException(PurchaseRefusedException.Reason.ACCOUNT_NOT_FOUND, null);
                    }
                    return authorizePurchase.execute(command);
                }, purchaseResult -> Success.of(purchaseResult.replayed() ? "replayed" : "authorized")
                        .withId("purchase.id", purchaseResult.purchaseId()));
        var response = new PurchaseAuthorizedResponse(result.purchaseId());
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(response);
    }
}
