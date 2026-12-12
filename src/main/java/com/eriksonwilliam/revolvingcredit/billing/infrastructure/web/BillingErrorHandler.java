package com.eriksonwilliam.revolvingcredit.billing.infrastructure.web;

import com.eriksonwilliam.revolvingcredit.billing.application.InvoiceClosingRefusedException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Erros do módulo para {@code ProblemDetail}. Vale só para os controllers deste
 * pacote e vem antes do tratamento global, que cuida dos erros do framework.
 */
@RestControllerAdvice(basePackageClasses = InvoiceController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class BillingErrorHandler {

    /**
     * Conta inexistente é 404; corte que não é posterior ao último fechado é 409,
     * porque conflita com o estado da conta; corte no futuro é 422.
     */
    @ExceptionHandler(InvoiceClosingRefusedException.class)
    ProblemDetail refused(InvoiceClosingRefusedException exception) {
        var status = switch (exception.reason()) {
            case ACCOUNT_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CYCLE_END_NOT_AFTER_LAST_CLOSED -> HttpStatus.CONFLICT;
            case CYCLE_END_IN_FUTURE -> HttpStatus.UNPROCESSABLE_CONTENT;
        };
        var problem = ProblemDetail.forStatusAndDetail(status, exception.getMessage());
        problem.setProperty("reason", exception.reason().name());
        return problem;
    }
}
