-- Módulo account: pagamentos aplicados ao saldo devedor (fase 4).
--
-- O payment aplica pagamentos pela porta pública AccountPayments; esta tabela é
-- do account e nenhum outro módulo a lê ou grava.
CREATE TABLE account_payment (
    -- Id do pagamento, definido pelo payment. Chave primária: o mesmo pagamento
    -- nunca é aplicado duas vezes à conta, mesmo se quem chama errar.
    id         UUID          NOT NULL,
    -- FK dentro do próprio módulo: permitida, a regra é não cruzar módulos.
    -- Sem índice próprio: nenhuma consulta por account_id existe ainda.
    account_id UUID          NOT NULL,
    amount     NUMERIC(19,2) NOT NULL,
    currency   CHAR(3)       NOT NULL,
    created_at TIMESTAMPTZ   NOT NULL,

    CONSTRAINT account_payment_pk PRIMARY KEY (id),
    CONSTRAINT account_payment_account_fk FOREIGN KEY (account_id) REFERENCES account (id),
    CONSTRAINT account_payment_amount_positive_ck CHECK (amount > 0),
    CONSTRAINT account_payment_currency_ck CHECK (currency ~ '^[A-Z]{3}$')
);
