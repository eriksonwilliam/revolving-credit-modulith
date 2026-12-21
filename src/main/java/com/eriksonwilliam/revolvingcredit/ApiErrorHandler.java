package com.eriksonwilliam.revolvingcredit;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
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
import org.springframework.security.access.AccessDeniedException;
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
 * erro inesperado vira 500 com texto fixo e é registrado no log. O log leva o tipo
 * e a pilha de cada causa, mas não a mensagem: mensagem de exceção inesperada não
 * tem formato garantido e pode trazer SQL com valores ou dado do cliente.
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

    @ExceptionHandler(AccessDeniedException.class)
    ProblemDetail accessDenied() {
        return SecurityErrorWriter.forbiddenProblem();
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail unexpected(Exception exception) {
        LOG.error("Erro inesperado ao atender requisição HTTP", withoutMessages(exception));
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Erro interno");
    }

    /**
     * Cópia da cadeia de causas com tipo e pilha, sem mensagem. Uma causa já vista
     * encerra a cadeia, para que um ciclo entre causas não vire recursão infinita.
     */
    static Throwable withoutMessages(Throwable original) {
        return withoutMessages(original, Collections.newSetFromMap(new IdentityHashMap<>()));
    }

    private static Throwable withoutMessages(Throwable original, Set<Throwable> seen) {
        seen.add(original);
        var cause = original.getCause();
        var copy = new RedactedException(original.getClass().getName(),
                cause == null || seen.contains(cause) ? null : withoutMessages(cause, seen));
        copy.setStackTrace(original.getStackTrace());
        return copy;
    }

    /** Leva o nome da classe original como mensagem; a pilha é copiada do original. */
    static final class RedactedException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        RedactedException(String originalType, Throwable cause) {
            super(originalType, cause, false, true);
        }
    }
}
