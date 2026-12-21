package com.eriksonwilliam.revolvingcredit.purchase.infrastructure.web;

import com.eriksonwilliam.revolvingcredit.BusinessOperation;
import com.eriksonwilliam.revolvingcredit.BusinessOperation.Success;
import com.eriksonwilliam.revolvingcredit.OwnerAuthorization;
import com.eriksonwilliam.revolvingcredit.purchase.application.AuthorizePurchase;
import com.eriksonwilliam.revolvingcredit.purchase.application.AuthorizePurchaseCommand;
import com.eriksonwilliam.revolvingcredit.purchase.application.PurchaseRefusedException;
import com.eriksonwilliam.revolvingcredit.purchase.domain.InvalidPurchaseDataException;
import com.eriksonwilliam.revolvingcredit.shared.InvalidMoneyException;
import io.micrometer.observation.ObservationRegistry;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Casca HTTP da autorização de compra. */
@RestController
@RequestMapping("/purchases")
class PurchaseController {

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
    @ResponseStatus(HttpStatus.CREATED)
    PurchaseAuthorizedResponse authorize(@AuthenticationPrincipal Jwt jwt, @RequestBody AuthorizePurchaseRequest request) {
        var command = new AuthorizePurchaseCommand(request.customerId(), request.amount(), request.currency());
        var purchaseId = BusinessOperation.named(observations, "credit.purchases", "purchase authorize")
                .id("customer.id", request.customerId())
                .invalidInput(InvalidMoneyException.class, InvalidPurchaseDataException.class)
                .refusal(PurchaseRefusedException.class, PurchaseRefusedException::reason)
                .observe(() -> {
                    if (!ownership.owns(request.customerId(), jwt.getSubject())) {
                        throw new PurchaseRefusedException(PurchaseRefusedException.Reason.ACCOUNT_NOT_FOUND, null);
                    }
                    return authorizePurchase.execute(command);
                }, id -> Success.of("authorized").withId("purchase.id", id));
        return new PurchaseAuthorizedResponse(purchaseId);
    }
}
