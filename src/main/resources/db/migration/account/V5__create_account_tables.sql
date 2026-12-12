-- Módulo account: dono exclusivo destas tabelas. Nenhum outro módulo lê, grava
-- ou referencia.
--
-- customer_id e credit_line_id são referências lógicas aos identificadores
-- publicados em CreditLimitApproved, sem FK para tabelas de outros módulos.
--
-- Os três valores monetários usam a mesma coluna currency: a moeda única da
-- conta é estrutura, não convenção. As CHECK constraints repetem as
-- invariantes do agregado Account.
CREATE TABLE account (
    -- UUID gerado pela aplicação: o agregado tem identidade antes de ser gravado.
    id                  UUID          NOT NULL,
    customer_id         UUID          NOT NULL,
    credit_line_id      UUID          NOT NULL,
    currency            CHAR(3)       NOT NULL,
    total_limit         NUMERIC(19,2) NOT NULL,
    outstanding_balance NUMERIC(19,2) NOT NULL,
    reserved_amount     NUMERIC(19,2) NOT NULL,
    created_at          TIMESTAMPTZ   NOT NULL,
    updated_at          TIMESTAMPTZ   NOT NULL,

    CONSTRAINT account_pk PRIMARY KEY (id),
    -- Índice único por cliente: serve ao lock da reserva
    -- (SELECT ... WHERE customer_id = ? FOR UPDATE) e à abertura idempotente.
    CONSTRAINT account_customer_uk UNIQUE (customer_id),
    -- Índice único por linha de crédito: chave de idempotência da abertura a
    -- partir de CreditLimitApproved.
    CONSTRAINT account_credit_line_uk UNIQUE (credit_line_id),

    CONSTRAINT account_currency_ck CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT account_total_limit_positive_ck CHECK (total_limit > 0),
    CONSTRAINT account_balance_not_negative_ck CHECK (outstanding_balance >= 0),
    CONSTRAINT account_reserved_not_negative_ck CHECK (reserved_amount >= 0),
    CONSTRAINT account_available_not_negative_ck CHECK (total_limit - outstanding_balance - reserved_amount >= 0),
    CONSTRAINT account_updated_after_created_ck CHECK (updated_at >= created_at)
);

-- Cada reserva feita na conta. O id é o de quem pediu (a compra), então a mesma
-- reserva não é gravada duas vezes.
CREATE TABLE account_limit_reservation (
    id         UUID          NOT NULL,
    -- FK dentro do próprio módulo: permitida, a regra é não cruzar módulos.
    -- Sem índice próprio: nenhuma consulta por account_id existe ainda, e linhas
    -- de account não são apagadas.
    account_id UUID          NOT NULL,
    amount     NUMERIC(19,2) NOT NULL,
    currency   CHAR(3)       NOT NULL,
    created_at TIMESTAMPTZ   NOT NULL,

    CONSTRAINT account_limit_reservation_pk PRIMARY KEY (id),
    CONSTRAINT account_limit_reservation_account_fk FOREIGN KEY (account_id) REFERENCES account (id),
    CONSTRAINT account_limit_reservation_amount_positive_ck CHECK (amount > 0),
    CONSTRAINT account_limit_reservation_currency_ck CHECK (currency ~ '^[A-Z]{3}$')
);
