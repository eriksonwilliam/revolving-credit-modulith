package com.eriksonwilliam.revolvingcredit.customer.application;

/**
 * Já existe cliente com o mesmo e-mail ou documento.
 *
 * <p>Não diz qual dos dois colidiu nem repete o valor: a mensagem pode chegar a
 * logs e a quem chamou.
 */
public class DuplicateCustomerException extends RuntimeException {

    public DuplicateCustomerException(Throwable cause) {
        super("Já existe cliente cadastrado com este e-mail ou documento", cause);
    }
}
