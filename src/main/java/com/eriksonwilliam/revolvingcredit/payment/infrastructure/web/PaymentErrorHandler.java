package com.eriksonwilliam.revolvingcredit.payment.infrastructure.web;

import com.eriksonwilliam.revolvingcredit.payment.application.PayableInvoiceNotFoundException;
import com.eriksonwilliam.revolvingcredit.payment.application.PaymentKeyConflictException;
import com.eriksonwilliam.revolvingcredit.payment.domain.InvalidPayableInvoiceException;
import com.eriksonwilliam.revolvingcredit.payment.domain.PaymentExceedsInvoiceBalanceException;
import com.eriksonwilliam.revolvingcredit.shared.CurrencyMismatchException;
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
@RestControllerAdvice(basePackageClasses = PaymentController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class PaymentErrorHandler {

    @ExceptionHandler({InvalidPayableInvoiceException.class, InvalidMoneyException.class})
    ProblemDetail invalid(RuntimeException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    @ExceptionHandler(PayableInvoiceNotFoundException.class)
    ProblemDetail notFound(PayableInvoiceNotFoundException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, exception.getMessage());
    }

    @ExceptionHandler(PaymentKeyConflictException.class)
    ProblemDetail conflict(PaymentKeyConflictException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
    }

    /**
     * Pagamento acima do saldo da fatura ou em outra moeda. A recusa do saldo
     * devedor pelo {@code account} não aparece aqui: pela regra atual não é
     * alcançável, e se acontecer é defeito, que responde 500.
     */
    @ExceptionHandler({PaymentExceedsInvoiceBalanceException.class, CurrencyMismatchException.class})
    ProblemDetail unprocessable(RuntimeException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, exception.getMessage());
    }
}
