-- Módulo purchase: dono exclusivo desta tabela. Nenhum outro módulo lê, grava
-- ou referencia.
--
-- customer_id é referência lógica, sem FK para tabelas de outros módulos. O id
-- da compra é também o id da reserva no account (account_limit_reservation.id),
-- ligação lógica, sem FK, gravada na mesma transação.
--
-- Só compras autorizadas são gravadas: recusa não deixa registro.
CREATE TABLE purchase (
    id            UUID          NOT NULL,
    customer_id   UUID          NOT NULL,
    amount        NUMERIC(19,2) NOT NULL,
    currency      CHAR(3)       NOT NULL,
    status        VARCHAR(16)   NOT NULL,
    authorized_at TIMESTAMPTZ   NOT NULL,

    -- Nenhum outro índice: não há consulta de compras ainda; a fase de
    -- fechamento de fatura definirá a consulta (e o índice) que precisar.
    CONSTRAINT purchase_pk PRIMARY KEY (id),
    CONSTRAINT purchase_amount_positive_ck CHECK (amount > 0),
    CONSTRAINT purchase_currency_ck CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT purchase_status_ck CHECK (status IN ('AUTHORIZED'))
);
