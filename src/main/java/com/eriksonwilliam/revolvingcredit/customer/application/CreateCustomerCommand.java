package com.eriksonwilliam.revolvingcredit.customer.application;

/** Dados brutos de entrada; a validação acontece nos objetos de valor do domínio. */
public record CreateCustomerCommand(String name, String email, String documentCountry, String documentNumber) {

    /** Comandos aparecem em logs de erro; dados pessoais ficam de fora. */
    @Override
    public String toString() {
        return "CreateCustomerCommand[dados pessoais omitidos]";
    }
}
