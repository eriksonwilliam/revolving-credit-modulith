package com.eriksonwilliam.revolvingcredit.purchase.infrastructure.web;

import com.eriksonwilliam.revolvingcredit.purchase.application.AuthorizePurchase;
import com.eriksonwilliam.revolvingcredit.purchase.application.AuthorizePurchaseCommand;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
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

    PurchaseController(AuthorizePurchase authorizePurchase) {
        this.authorizePurchase = authorizePurchase;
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
    PurchaseAuthorizedResponse authorize(@RequestBody AuthorizePurchaseRequest request) {
        return new PurchaseAuthorizedResponse(authorizePurchase.execute(
                new AuthorizePurchaseCommand(request.customerId(), request.amount(), request.currency())));
    }
}
