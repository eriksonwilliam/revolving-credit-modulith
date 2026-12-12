package com.eriksonwilliam.revolvingcredit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Tratamento global dos erros HTTP, sempre em {@code ProblemDetail}.
 *
 * <p>Cada módulo mapeia os próprios erros num handler do seu pacote web, que vem
 * antes deste. Aqui ficam só os erros do framework (corpo ilegível, cabeçalho
 * ausente, tipo inválido, rota inexistente) e o erro inesperado. Fica no pacote
 * raiz porque não pertence a nenhum módulo e não conhece nenhum deles.
 *
 * <p>Nenhuma resposta leva pilha, SQL, nome de classe ou mensagem interna: o
 * erro inesperado vira 500 com texto fixo e é registrado no log.
 */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
class ApiErrorHandler extends ResponseEntityExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(ApiErrorHandler.class);

    /** A mensagem do Jackson cita tipos e posições internas; a resposta não a repete. */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "Corpo da requisição ausente, malformado ou com campo obrigatório faltando");
        return handleExceptionInternal(exception, problem, headers, HttpStatus.BAD_REQUEST, request);
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail unexpected(Exception exception) {
        LOG.error("Erro inesperado ao atender requisição HTTP", exception);
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Erro interno");
    }
}
