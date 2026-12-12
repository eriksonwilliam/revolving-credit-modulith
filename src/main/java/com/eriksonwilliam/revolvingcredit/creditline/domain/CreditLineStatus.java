package com.eriksonwilliam.revolvingcredit.creditline.domain;

public enum CreditLineStatus {
    /** Linha aberta para o cliente, aguardando a decisão de limite. */
    PENDING,
    /** Limite aprovado. */
    APPROVED
}
