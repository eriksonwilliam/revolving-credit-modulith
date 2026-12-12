package com.eriksonwilliam.revolvingcredit.payment.application;

/** Porta do registro auditável de eventos recusados. */
public interface RejectedEventRepository {

    /** Grava a recusa; a mesma origem recusada de novo não duplica o registro. */
    void record(RejectedEvent rejected);
}
