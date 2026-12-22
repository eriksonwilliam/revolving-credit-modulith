-- Uma chave por intenção de compra e dono autenticado.
CREATE TABLE purchase_idempotency (
    owner_subject   VARCHAR(255) NOT NULL,
    idempotency_key UUID         NOT NULL,
    purchase_id     UUID         NOT NULL,

    CONSTRAINT purchase_idempotency_pk PRIMARY KEY (owner_subject, idempotency_key),
    CONSTRAINT purchase_idempotency_purchase_uk UNIQUE (purchase_id),
    CONSTRAINT purchase_idempotency_owner_subject_not_blank_ck CHECK (btrim(owner_subject) <> ''),
    -- A chave é reivindicada antes de reservar o limite; a compra é inserida
    -- depois, na mesma transação.
    CONSTRAINT purchase_idempotency_purchase_fk FOREIGN KEY (purchase_id) REFERENCES purchase (id)
        DEFERRABLE INITIALLY DEFERRED
);
