package com.eriksonwilliam.revolvingcredit.purchase.infrastructure.web;

import com.eriksonwilliam.revolvingcredit.purchase.application.PurchaseKeyConflictException;
import com.eriksonwilliam.revolvingcredit.purchase.application.PurchaseRefusedException;
import com.eriksonwilliam.revolvingcredit.purchase.domain.InvalidPurchaseDataException;
import com.eriksonwilliam.revolvingcredit.shared.InvalidMoneyException;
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
@RestControllerAdvice(basePackageClasses = PurchaseController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class PurchaseErrorHandler {

    @ExceptionHandler({InvalidPurchaseDataException.class, InvalidMoneyException.class})
    ProblemDetail invalid(RuntimeException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    /** Conta inexistente é 404; limite insuficiente e moeda diferente da conta são 422. */
    @ExceptionHandler(PurchaseRefusedException.class)
    ProblemDetail refused(PurchaseRefusedException exception) {
        var status = switch (exception.reason()) {
            case ACCOUNT_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case INSUFFICIENT_AVAILABLE_LIMIT, CURRENCY_MISMATCH -> HttpStatus.UNPROCESSABLE_CONTENT;
        };
        var problem = ProblemDetail.forStatusAndDetail(status, exception.getMessage());
        problem.setProperty("reason", exception.reason().name());
        return problem;
    }

    @ExceptionHandler(PurchaseKeyConflictException.class)
    ProblemDetail conflict(PurchaseKeyConflictException exception) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
        problem.setProperty("reason", "KEY_CONFLICT");
        return problem;
    }
}
