package com.eriksonwilliam.revolvingcredit.creditline.infrastructure.web;

import com.eriksonwilliam.revolvingcredit.creditline.application.ConcurrentCreditLineUpdateException;
import com.eriksonwilliam.revolvingcredit.creditline.application.CreditLineNotFoundException;
import com.eriksonwilliam.revolvingcredit.creditline.domain.CreditLineStateException;
import com.eriksonwilliam.revolvingcredit.creditline.domain.InvalidCreditLineDataException;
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
@RestControllerAdvice(basePackageClasses = CreditLimitController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class CreditLineErrorHandler {

    @ExceptionHandler({InvalidCreditLineDataException.class, InvalidMoneyException.class})
    ProblemDetail invalid(RuntimeException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    @ExceptionHandler(CreditLineNotFoundException.class)
    ProblemDetail notFound(CreditLineNotFoundException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, exception.getMessage());
    }

    @ExceptionHandler({CreditLineStateException.class, ConcurrentCreditLineUpdateException.class})
    ProblemDetail conflict(RuntimeException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
    }
}
