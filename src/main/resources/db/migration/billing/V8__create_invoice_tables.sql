-- Módulo billing: dono exclusivo destas tabelas. Nenhum outro módulo lê, grava
-- ou referencia.
--
-- customer_id e purchase_id são referências lógicas a identificadores de outros
-- módulos, sem FK (ADR-003).

CREATE TABLE invoice (
    -- UUID gerado pela aplicação; é a chave de idempotência dos consumidores de
    -- InvoiceClosed.
    id             UUID          NOT NULL,
    customer_id    UUID          NOT NULL,
    -- Corte do ciclo, exclusivo. O ciclo é identificado por (customer_id, cycle_end).
    cycle_end      TIMESTAMPTZ   NOT NULL,
    closed_at      TIMESTAMPTZ   NOT NULL,
    -- Preenchidos na mesma transação que insere a linha: o fechamento grava
    -- primeiro a chave do ciclo e só depois de faturar a conta conhece o total.
    -- Nenhuma transação confirmada os deixa nulos; a CHECK exige os três juntos.
    currency       CHAR(3)       NULL,
    total          NUMERIC(19,2) NULL,
    purchase_count INTEGER       NULL,

    CONSTRAINT invoice_pk PRIMARY KEY (id),
    -- Índice único por ciclo: serve ao INSERT ... ON CONFLICT (customer_id,
    -- cycle_end) que serializa fechamentos do mesmo ciclo, e à leitura da fatura
    -- existente num fechamento repetido.
    CONSTRAINT invoice_customer_cycle_uk UNIQUE (customer_id, cycle_end),

    CONSTRAINT invoice_totals_together_ck
        CHECK ((currency IS NULL) = (total IS NULL) AND (total IS NULL) = (purchase_count IS NULL)),
    CONSTRAINT invoice_currency_ck CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT invoice_total_not_negative_ck CHECK (total >= 0),
    CONSTRAINT invoice_purchase_count_not_negative_ck CHECK (purchase_count >= 0),
    CONSTRAINT invoice_closed_not_before_cycle_end_ck CHECK (closed_at >= cycle_end)
);

-- Uma linha por compra cobrada.
CREATE TABLE invoice_line (
    -- FK dentro do próprio módulo: permitida, a regra é não cruzar módulos.
    invoice_id   UUID          NOT NULL,
    purchase_id  UUID          NOT NULL,
    amount       NUMERIC(19,2) NOT NULL,
    currency     CHAR(3)       NOT NULL,
    purchased_at TIMESTAMPTZ   NOT NULL,

    -- A chave primária começa por invoice_id e serve à leitura das compras de
    -- uma fatura (WHERE invoice_id = ?).
    CONSTRAINT invoice_line_pk PRIMARY KEY (invoice_id, purchase_id),
    -- Uma compra é cobrada em no máximo uma fatura, mesmo se a aplicação errar.
    CONSTRAINT invoice_line_purchase_uk UNIQUE (purchase_id),
    CONSTRAINT invoice_line_invoice_fk FOREIGN KEY (invoice_id) REFERENCES invoice (id),
    CONSTRAINT invoice_line_amount_positive_ck CHECK (amount > 0),
    CONSTRAINT invoice_line_currency_ck CHECK (currency ~ '^[A-Z]{3}$')
);
