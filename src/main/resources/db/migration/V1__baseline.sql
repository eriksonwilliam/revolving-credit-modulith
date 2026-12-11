-- Linha de base do histórico do Flyway.
--
-- Nenhuma tabela de negócio nesta fase: cada módulo cria as suas próprias
-- tabelas em migrations versionadas quando sua funcionalidade for implementada.
-- Migrations já aplicadas nunca são alteradas; toda mudança é uma versão nova.
COMMENT ON SCHEMA public IS 'revolving-credit-modulith';
