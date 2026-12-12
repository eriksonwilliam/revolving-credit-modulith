package com.eriksonwilliam.revolvingcredit.customer.domain;

/**
 * Dado cadastral rejeitado por uma regra do domínio.
 *
 * <p>A mensagem nunca inclui o valor recebido: ele pode ser um dado pessoal e
 * mensagens de exceção costumam acabar em logs.
 */
public class InvalidCustomerDataException extends RuntimeException {

    private final String field;

    public InvalidCustomerDataException(String field, String reason) {
        super("Dado cadastral inválido em '%s': %s".formatted(field, reason));
        this.field = field;
    }

    public String field() {
        return field;
    }
}
