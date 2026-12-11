package com.eriksonwilliam.revolvingcredit.customer.domain;

/** Operação não permitida na situação cadastral atual do cliente. */
public class CustomerStateException extends RuntimeException {

    public CustomerStateException(String message) {
        super(message);
    }
}
