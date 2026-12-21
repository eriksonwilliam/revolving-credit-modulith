package com.eriksonwilliam.revolvingcredit.customer.application;

/**
 * Dados brutos de entrada; a validação dos dados cadastrais acontece nos objetos
 * de valor do domínio. {@code ownerSubject} é o {@code sub} do token autenticado.
 */
public record CreateCustomerCommand(String name, String email, String documentCountry, String documentNumber,
        String ownerSubject) {

    /** Comandos aparecem em logs de erro; dados pessoais ficam de fora. */
    @Override
    public String toString() {
        return "CreateCustomerCommand[dados pessoais omitidos]";
    }
}
