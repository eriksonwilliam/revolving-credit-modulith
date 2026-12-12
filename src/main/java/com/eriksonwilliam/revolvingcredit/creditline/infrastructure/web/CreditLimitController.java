package com.eriksonwilliam.revolvingcredit.creditline.infrastructure.web;

import com.eriksonwilliam.revolvingcredit.creditline.application.ApproveCreditLimit;
import com.eriksonwilliam.revolvingcredit.creditline.application.ApproveCreditLimitCommand;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;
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

    CreditLimitController(ApproveCreditLimit approveCreditLimit) {
        this.approveCreditLimit = approveCreditLimit;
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
    CreditLimitApprovedResponse approve(@PathVariable UUID customerId,
            @RequestBody ApproveCreditLimitRequest request) {
        var creditLineId = approveCreditLimit.execute(
                new ApproveCreditLimitCommand(customerId, request.amount(), request.currency()));
        return new CreditLimitApprovedResponse(creditLineId, customerId);
    }
}
