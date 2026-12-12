package com.eriksonwilliam.revolvingcredit.customer.domain;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * E-mail normalizado em minúsculas, que é a forma usada para unicidade.
 *
 * <p>A validação é sintática e pragmática, não a gramática completa da RFC 5322:
 * parte local com até 64 caracteres sem pontos nas pontas ou consecutivos,
 * domínio com ao menos um ponto e endereço com até 254 caracteres (RFC 5321).
 * Endereços com aspas ou IP literal são rejeitados de propósito.
 */
public record EmailAddress(String value) {

    public static final int MAX_LENGTH = 254;

    private static final String LOCAL_ATOM = "[a-z0-9!#$%&'*+/=?^_`{|}~-]+";
    private static final String DOMAIN_LABEL = "[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?";
    private static final Pattern FORMAT = Pattern.compile(
            "^(?=.{1," + MAX_LENGTH + "}$)(?=.{1,64}@)"
                    + LOCAL_ATOM + "(?:\\." + LOCAL_ATOM + ")*"
                    + "@" + DOMAIN_LABEL + "(?:\\." + DOMAIN_LABEL + ")+$");

    public EmailAddress {
        if (value == null) {
            throw new InvalidCustomerDataException("email", "obrigatório");
        }
        value = value.strip().toLowerCase(Locale.ROOT);
        if (!FORMAT.matcher(value).matches()) {
            throw new InvalidCustomerDataException("email", "formato inválido");
        }
    }

    /** Primeira letra da parte local e o domínio: suficiente para suporte, inútil para coleta. */
    public String masked() {
        int at = value.indexOf('@');
        return value.charAt(0) + "***" + value.substring(at);
    }

    @Override
    public String toString() {
        return masked();
    }
}
