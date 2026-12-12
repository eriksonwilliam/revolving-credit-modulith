-- Módulo notification: registro auditável das notificações ao titular (fase 4).
-- Tabela do notification; nenhum outro módulo a lê ou grava. Sem envio real e
-- sem dados pessoais: só identificadores e instantes vindos dos eventos.
CREATE TABLE notification (
    kind          VARCHAR(40)  NOT NULL,
    -- Id do fato na origem: linha de crédito, fatura ou pagamento. Não há FK,
    -- porque as tabelas de origem pertencem a outros módulos.
    source_id     UUID         NOT NULL,
    customer_id   UUID         NOT NULL,
    event_version INTEGER      NOT NULL,
    occurred_at   TIMESTAMPTZ  NOT NULL,
    recorded_at   TIMESTAMPTZ  NOT NULL,

    -- Chave de idempotência: a reentrega do mesmo evento cai no ON CONFLICT
    -- (kind, source_id) DO NOTHING. Nenhum outro índice, porque nenhuma outra
    -- consulta existe nesta versão.
    CONSTRAINT notification_pk PRIMARY KEY (kind, source_id),
    CONSTRAINT notification_kind_ck CHECK (kind IN ('CREDIT_LIMIT_APPROVED', 'INVOICE_CLOSED', 'PAYMENT_APPLIED'))
);
