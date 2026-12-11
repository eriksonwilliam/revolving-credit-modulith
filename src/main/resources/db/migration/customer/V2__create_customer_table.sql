-- Módulo customer: dono exclusivo desta tabela. Nenhum outro módulo lê, grava
-- ou referencia (sem FK entre módulos).
--
-- Tamanhos e formatos espelham os objetos de valor do domínio; as CHECK
-- constraints repetem as regras para que nenhum caminho fora da aplicação grave
-- dado fora do formato.
CREATE TABLE customer (
    -- UUID gerado pela aplicação: o agregado tem identidade antes de ser gravado.
    id               UUID         NOT NULL,
    name             VARCHAR(150) NOT NULL,
    -- Sempre em minúsculas (normalizado no domínio).
    email            VARCHAR(254) NOT NULL,
    document_country CHAR(2)      NOT NULL,
    document_number  VARCHAR(20)  NOT NULL,
    status           VARCHAR(16)  NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL,
    updated_at       TIMESTAMPTZ  NOT NULL,

    CONSTRAINT customer_pk PRIMARY KEY (id),
    -- Índices únicos: servem à detecção de duplicidade no insert e às futuras
    -- buscas por e-mail ou documento. Nenhum outro índice é necessário hoje:
    -- a única consulta existente é por id, servida pela chave primária.
    CONSTRAINT customer_email_uk UNIQUE (email),
    CONSTRAINT customer_document_uk UNIQUE (document_country, document_number),

    CONSTRAINT customer_email_lowercase_ck CHECK (email = lower(email)),
    CONSTRAINT customer_document_country_ck CHECK (document_country ~ '^[A-Z]{2}$'),
    CONSTRAINT customer_document_number_ck CHECK (document_number ~ '^[A-Z0-9]{5,20}$'),
    CONSTRAINT customer_status_ck CHECK (status IN ('ACTIVE', 'INACTIVE')),
    CONSTRAINT customer_updated_after_created_ck CHECK (updated_at >= created_at)
);
