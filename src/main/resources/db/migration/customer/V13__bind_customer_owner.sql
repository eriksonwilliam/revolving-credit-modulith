-- Vínculo do cliente ao sujeito autenticado dono dele. O sujeito vem do claim
-- `sub` de um JWT validado, nunca de dados enviados pelo chamador.
ALTER TABLE customer
    ADD COLUMN owner_subject VARCHAR(255) NOT NULL,
    ADD CONSTRAINT customer_owner_subject_not_blank_ck CHECK (btrim(owner_subject) <> '');
