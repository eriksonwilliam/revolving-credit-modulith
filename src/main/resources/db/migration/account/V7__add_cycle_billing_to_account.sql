-- Módulo account: faturamento de ciclo (fase 3).
--
-- O billing fatura um ciclo pela porta pública AccountBilling; estas colunas
-- são do account e nenhum outro módulo as lê ou grava.

-- Último corte faturado na conta. Nulo enquanto nenhum ciclo foi faturado. O
-- agregado exige que cada corte novo seja posterior a este.
ALTER TABLE account
    ADD COLUMN last_billed_cycle_end TIMESTAMPTZ NULL;

-- Corte em que a reserva foi faturada. Nulo enquanto a reserva está em aberto;
-- preenchido uma única vez, então a mesma reserva nunca entra em duas faturas.
ALTER TABLE account_limit_reservation
    ADD COLUMN billed_cycle_end TIMESTAMPTZ NULL,
    -- O corte é exclusivo: só reservas criadas antes dele entram no ciclo.
    ADD CONSTRAINT account_limit_reservation_billed_after_created_ck
        CHECK (billed_cycle_end IS NULL OR billed_cycle_end > created_at);

-- Serve à leitura e à marcação do faturamento:
--   WHERE account_id = ? AND billed_cycle_end IS NULL AND created_at < ?
-- Parcial: reservas já faturadas não interessam ao fechamento, então o índice
-- só guarda as que estão em aberto.
CREATE INDEX account_limit_reservation_unbilled_idx
    ON account_limit_reservation (account_id, created_at)
    WHERE billed_cycle_end IS NULL;
