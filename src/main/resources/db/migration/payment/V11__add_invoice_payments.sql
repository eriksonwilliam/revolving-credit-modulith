-- Módulo payment: pagamentos sobre a fatura a pagar e registro de eventos
-- recusados (fase 4). Tabelas do payment; nenhum outro módulo as lê ou grava.

-- Valor já pago da fatura. Começa em zero; nunca passa do valor devido, porque
-- não há saldo credor nesta versão.
ALTER TABLE payable_invoice
    ADD COLUMN amount_paid NUMERIC(19,2) NOT NULL DEFAULT 0,
    ADD CONSTRAINT payable_invoice_amount_paid_range_ck CHECK (amount_paid >= 0 AND amount_paid <= amount_due);

-- Um pagamento por chave de idempotência.
CREATE TABLE invoice_payment (
    -- Id do pagamento, gerado pela aplicação; é também o id da baixa no account.
    id              UUID          NOT NULL,
    -- Chave enviada por quem paga. Índice único: serve ao INSERT ... ON CONFLICT
    -- (idempotency_key) que impede pagar duas vezes, e à leitura do pagamento
    -- original quando a chave se repete.
    idempotency_key UUID          NOT NULL,
    invoice_id      UUID          NOT NULL,
    amount          NUMERIC(19,2) NOT NULL,
    currency        CHAR(3)       NOT NULL,
    paid_at         TIMESTAMPTZ   NOT NULL,

    CONSTRAINT invoice_payment_pk PRIMARY KEY (id),
    CONSTRAINT invoice_payment_idempotency_key_uk UNIQUE (idempotency_key),
    -- FK dentro do próprio módulo. Verificada no commit: o pagamento reserva a
    -- chave antes de confirmar que a fatura existe, e uma fatura inexistente é
    -- recusada com erro tipado, que desfaz a transação antes da verificação.
    CONSTRAINT invoice_payment_invoice_fk FOREIGN KEY (invoice_id) REFERENCES payable_invoice (invoice_id)
        DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT invoice_payment_amount_positive_ck CHECK (amount > 0),
    CONSTRAINT invoice_payment_currency_ck CHECK (currency ~ '^[A-Z]{3}$')
);

-- Eventos recusados na entrada (versão desconhecida, valor inválido), guardados
-- para auditoria. A publicação conclui em vez de falhar a cada reenvio.
CREATE TABLE payment_rejected_event (
    event_type  VARCHAR(100) NOT NULL,
    source_id   UUID         NOT NULL,
    reason      TEXT         NOT NULL,
    rejected_at TIMESTAMPTZ  NOT NULL,

    -- A mesma origem recusada de novo não duplica o registro (ON CONFLICT DO NOTHING).
    CONSTRAINT payment_rejected_event_pk PRIMARY KEY (event_type, source_id)
);
