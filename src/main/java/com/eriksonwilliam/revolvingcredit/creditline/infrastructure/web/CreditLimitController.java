package com.eriksonwilliam.revolvingcredit.creditline.infrastructure.web;

import com.eriksonwilliam.revolvingcredit.BusinessOperation;
import com.eriksonwilliam.revolvingcredit.BusinessOperation.Success;
import com.eriksonwilliam.revolvingcredit.OwnerAuthorization;
import com.eriksonwilliam.revolvingcredit.creditline.application.ApproveCreditLimit;
import com.eriksonwilliam.revolvingcredit.creditline.application.ApproveCreditLimitCommand;
import com.eriksonwilliam.revolvingcredit.creditline.application.ConcurrentCreditLineUpdateException;
import com.eriksonwilliam.revolvingcredit.creditline.application.CreditLineNotFoundException;
import com.eriksonwilliam.revolvingcredit.creditline.domain.CreditLineStateException;
import com.eriksonwilliam.revolvingcredit.creditline.domain.InvalidCreditLineDataException;
import com.eriksonwilliam.revolvingcredit.shared.InvalidMoneyException;
import io.micrometer.observation.ObservationRegistry;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Casca HTTP da aprovação de limite. A linha de crédito é aberta por evento
 * depois do cadastro; até lá, a aprovação responde 404.
 */
@RestController
class CreditLimitController {

    private final ApproveCreditLimit approveCreditLimit;
    private final OwnerAuthorization ownership;
    private final ObservationRegistry observations;

    CreditLimitController(ApproveCreditLimit approveCreditLimit, OwnerAuthorization ownership,
            ObservationRegistry observations) {
        this.approveCreditLimit = approveCreditLimit;
        this.ownership = ownership;
        this.observations = observations;
    }

    record ApproveCreditLimitRequest(BigDecimal amount, String currency) {

        ApproveCreditLimitRequest {
            Objects.requireNonNull(amount, "amount");
            Objects.requireNonNull(currency, "currency");
        }
    }

    record CreditLimitApprovedResponse(UUID creditLineId, UUID customerId) {
    }

    @PostMapping("/customers/{customerId}/credit-limit")
    CreditLimitApprovedResponse approve(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID customerId,
            @RequestBody ApproveCreditLimitRequest request) {
        var command = new ApproveCreditLimitCommand(customerId, request.amount(), request.currency());
        var creditLineId = BusinessOperation.named(observations, "credit.limit.approvals", "credit limit approve")
                .id("customer.id", customerId)
                .invalidInput(InvalidMoneyException.class, InvalidCreditLineDataException.class)
                .refusal(CreditLineNotFoundException.class, "credit_line_not_found")
                .refusal(CreditLineStateException.class, "already_approved")
                .refusal(ConcurrentCreditLineUpdateException.class, "concurrent_update")
                .observe(() -> {
                    if (!ownership.owns(customerId, jwt.getSubject())) {
                        throw new CreditLineNotFoundException(customerId);
                    }
                    return approveCreditLimit.execute(command);
                }, id -> Success.of("approved").withId("credit_line.id", id));
        return new CreditLimitApprovedResponse(creditLineId, customerId);
    }
}
