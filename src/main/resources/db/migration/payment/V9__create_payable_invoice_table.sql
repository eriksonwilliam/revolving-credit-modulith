-- Módulo payment: dono exclusivo desta tabela. Nenhum outro módulo lê, grava ou
-- referencia.
--
-- Uma linha por fatura fechada, registrada a partir de InvoiceClosed. invoice_id
-- e customer_id são referências lógicas a identificadores publicados pelo
-- billing, sem FK (ADR-003). Nesta versão não há regra de pagamento: a tabela só
-- guarda o que foi recebido no evento.
CREATE TABLE payable_invoice (
    -- Chave primária = id da fatura: é a chave de idempotência do consumidor
    -- (INSERT ... ON CONFLICT (invoice_id) DO NOTHING). Nenhuma outra consulta
    -- existe ainda, então nenhum outro índice.
    invoice_id     UUID          NOT NULL,
    customer_id    UUID          NOT NULL,
    cycle_end      TIMESTAMPTZ   NOT NULL,
    currency       CHAR(3)       NOT NULL,
    amount_due     NUMERIC(19,2) NOT NULL,
    purchase_count INTEGER       NOT NULL,
    closed_at      TIMESTAMPTZ   NOT NULL,
    registered_at  TIMESTAMPTZ   NOT NULL,

    CONSTRAINT payable_invoice_pk PRIMARY KEY (invoice_id),
    CONSTRAINT payable_invoice_currency_ck CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT payable_invoice_amount_not_negative_ck CHECK (amount_due >= 0),
    CONSTRAINT payable_invoice_purchase_count_not_negative_ck CHECK (purchase_count >= 0)
);
