-- Event Publication Registry do Spring Modulith (JDBC).
--
-- DDL copiado sem alterações de schemas/v2/schema-postgresql.sql do artefato
-- org.springframework.modulith:spring-modulith-events-jdbc:2.2.0 (Apache-2.0),
-- que é a estrutura padrão da versão 2.x. A tabela de arquivo não é criada
-- porque o modo de conclusão usado é o padrão (UPDATE), não ARCHIVE.
--
-- A inicialização automática do Modulith fica desligada
-- (spring.modulith.events.jdbc.schema-initialization.enabled=false): o Flyway é
-- a única fonte de evolução do schema. Ao atualizar o Spring Modulith, comparar
-- o DDL oficial da nova versão e criar uma migration nova se ele mudar.
CREATE TABLE IF NOT EXISTS event_publication
(
  id                     UUID NOT NULL,
  listener_id            TEXT NOT NULL,
  event_type             TEXT NOT NULL,
  serialized_event       TEXT NOT NULL,
  publication_date       TIMESTAMP WITH TIME ZONE NOT NULL,
  completion_date        TIMESTAMP WITH TIME ZONE,
  status                 TEXT,
  completion_attempts    INT,
  last_resubmission_date TIMESTAMP WITH TIME ZONE,
  PRIMARY KEY (id)
);
CREATE INDEX IF NOT EXISTS event_publication_serialized_event_hash_idx ON event_publication USING hash(serialized_event);
CREATE INDEX IF NOT EXISTS event_publication_by_completion_date_idx ON event_publication (completion_date);
