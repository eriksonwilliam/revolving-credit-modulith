package com.eriksonwilliam.revolvingcredit.customer.infrastructure.web;

import com.eriksonwilliam.revolvingcredit.customer.application.DuplicateCustomerException;
import com.eriksonwilliam.revolvingcredit.customer.domain.InvalidCustomerDataException;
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
@RestControllerAdvice(basePackageClasses = CustomerController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class CustomerErrorHandler {

    @ExceptionHandler(InvalidCustomerDataException.class)
    ProblemDetail invalid(InvalidCustomerDataException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    /** A mensagem é genérica de propósito: não revela se foi o e-mail ou o documento. */
    @ExceptionHandler(DuplicateCustomerException.class)
    ProblemDetail duplicate(DuplicateCustomerException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
    }
}
