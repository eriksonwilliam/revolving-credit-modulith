package com.eriksonwilliam.revolvingcredit.customer.domain;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Documento de identificação emitido por um país.
 *
 * <p>Genérico de propósito: país no padrão ISO 3166-1 alfa-2 e número
 * alfanumérico normalizado (sem pontuação, em maiúsculas, de 5 a 20
 * caracteres). Não valida dígito verificador de nenhum documento nacional; essa
 * regra pertence a um verificador de identidade, não ao cadastro.
 *
 * <p>O par (país, número) identifica o cliente: não há dois clientes com o
 * mesmo documento.
 */
public record IdentityDocument(String country, String number) {

    private static final Set<String> ISO_COUNTRIES = Set.of(Locale.getISOCountries());
    private static final Pattern SEPARATORS = Pattern.compile("[\\s.\\-/]");
    private static final Pattern NUMBER_FORMAT = Pattern.compile("^[A-Z0-9]{5,20}$");

    public IdentityDocument {
        if (country == null) {
            throw new InvalidCustomerDataException("document.country", "obrigatório");
        }
        country = country.strip().toUpperCase(Locale.ROOT);
        if (!ISO_COUNTRIES.contains(country)) {
            throw new InvalidCustomerDataException("document.country", "deve ser um código ISO 3166-1 alfa-2");
        }
        if (number == null) {
            throw new InvalidCustomerDataException("document.number", "obrigatório");
        }
        number = SEPARATORS.matcher(number).replaceAll("").toUpperCase(Locale.ROOT);
        if (!NUMBER_FORMAT.matcher(number).matches()) {
            throw new InvalidCustomerDataException("document.number",
                    "deve ter de 5 a 20 letras ou dígitos");
        }
    }

    /** País e só os dois últimos caracteres do número. */
    public String masked() {
        return country + ":" + "*".repeat(number.length() - 2) + number.substring(number.length() - 2);
    }

    @Override
    public String toString() {
        return masked();
    }
}
