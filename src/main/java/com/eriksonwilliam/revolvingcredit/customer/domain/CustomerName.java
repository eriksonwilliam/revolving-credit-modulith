package com.eriksonwilliam.revolvingcredit.customer.domain;

/**
 * Nome do cliente, normalizado: sem espaços nas pontas e com espaços internos
 * colapsados. Tamanho medido em code points, como o {@code VARCHAR} do PostgreSQL.
 */
public record CustomerName(String value) {

    public static final int MIN_LENGTH = 2;
    public static final int MAX_LENGTH = 150;

    public CustomerName {
        if (value == null) {
            throw new InvalidCustomerDataException("name", "obrigatório");
        }
        value = value.strip().replaceAll("\\s+", " ");
        int length = value.codePointCount(0, value.length());
        if (length < MIN_LENGTH || length > MAX_LENGTH) {
            throw new InvalidCustomerDataException("name",
                    "deve ter entre %d e %d caracteres".formatted(MIN_LENGTH, MAX_LENGTH));
        }
        if (value.codePoints().noneMatch(Character::isLetter)) {
            throw new InvalidCustomerDataException("name", "deve conter ao menos uma letra");
        }
        if (value.codePoints().anyMatch(Character::isISOControl)) {
            throw new InvalidCustomerDataException("name", "não pode conter caracteres de controle");
        }
    }
}
