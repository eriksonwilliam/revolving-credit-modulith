-- Módulo creditline: dono exclusivo desta tabela. Nenhum outro módulo lê, grava
-- ou referencia.
--
-- customer_id é uma referência lógica ao identificador publicado no evento
-- CustomerRegistered, sem FK para a tabela customer: os módulos não compartilham
-- tabela nem integridade referencial, e a linha nasce de um evento entregue
-- depois do commit do cadastro.
--
-- As CHECK constraints repetem as invariantes do agregado CreditLine.
CREATE TABLE credit_line (
    -- UUID gerado pela aplicação: o agregado tem identidade antes de ser gravado.
    id                      UUID          NOT NULL,
    customer_id             UUID          NOT NULL,
    status                  VARCHAR(16)   NOT NULL,
    -- Money: NUMERIC(19,2) mais o código ISO 4217. Vazios enquanto PENDING.
    approved_limit_amount   NUMERIC(19,2),
    approved_limit_currency CHAR(3),
    created_at              TIMESTAMPTZ   NOT NULL,
    updated_at              TIMESTAMPTZ   NOT NULL,
    approved_at             TIMESTAMPTZ,
    -- Controle de concorrência otimista da aprovação.
    version                 BIGINT        NOT NULL,

    CONSTRAINT credit_line_pk PRIMARY KEY (id),
    -- Índice único: serve ao ON CONFLICT da abertura idempotente e à busca por
    -- cliente feita na aprovação. Nenhum outro índice é necessário hoje.
    CONSTRAINT credit_line_customer_uk UNIQUE (customer_id),

    CONSTRAINT credit_line_status_ck CHECK (status IN ('PENDING', 'APPROVED')),
    CONSTRAINT credit_line_currency_ck CHECK (approved_limit_currency ~ '^[A-Z]{3}$'),
    CONSTRAINT credit_line_pending_without_limit_ck CHECK (
        status <> 'PENDING'
        OR (approved_limit_amount IS NULL AND approved_limit_currency IS NULL AND approved_at IS NULL)),
    CONSTRAINT credit_line_approved_with_limit_ck CHECK (
        status <> 'APPROVED'
        OR (approved_limit_amount > 0 AND approved_limit_currency IS NOT NULL AND approved_at IS NOT NULL)),
    CONSTRAINT credit_line_updated_after_created_ck CHECK (updated_at >= created_at),
    CONSTRAINT credit_line_version_ck CHECK (version >= 0)
);
