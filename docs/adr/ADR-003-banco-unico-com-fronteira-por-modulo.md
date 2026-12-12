# ADR-003 — Um PostgreSQL, com fronteira de dados por módulo

- **Status:** aceito
- **Data:** 2026-12-11
- **Fase:** 3 (`billing`); registra uma regra seguida desde a fase 1, agora que
  cinco módulos têm tabelas.
- **Relacionado:** [ADR-000](ADR-000-stack.md), [ADR-001](ADR-001-monolito-modular.md),
  [ADR-002](ADR-002-eventos-com-registro-transacional.md)

## Contexto

O monólito modular (ADR-001) roda numa única aplicação com um único banco
PostgreSQL. Na fase 3, `customer`, `creditline`, `account`, `purchase`,
`billing` e `payment` têm tabelas próprias, e o `billing` precisa transformar
reservas do `account` em saldo devedor. A pergunta é como impedir que um módulo
leia ou escreva dados de outro, quando tecnicamente todos alcançam todas as
tabelas.

## Decisão

1. **Um único banco PostgreSQL**, um único schema (`public`) e um único usuário
   de aplicação, configurados por `DB_URL`, `DB_USERNAME` e `DB_PASSWORD`.
2. **Cada tabela tem um único módulo dono.** Só o adapter de infraestrutura do
   dono executa SQL sobre ela. Outro módulo que precisa do dado usa a API
   pública do dono (porta síncrona ou evento).
3. **Migrations numa pasta por dono**, com numeração global:
   `db/migration/<módulo>/V<n>__....sql`. O Flyway varre as subpastas de
   `classpath:db/migration`, então a ordem continua única e determinística.
4. **Nenhuma chave estrangeira entre tabelas de módulos diferentes.** Um módulo
   guarda o identificador de outro como coluna simples (`customer_id`,
   `credit_line_id`, `purchase id`). FK dentro do mesmo módulo é permitida
   (`account_limit_reservation → account`, `invoice_line → invoice`).
5. **Operações que precisam de atomicidade entre módulos** passam pela porta
   pública do dono dentro da transação de quem chama (`Propagation.MANDATORY`),
   nunca por SQL direto na tabela do outro. É o caso de `purchase → account`
   (fase 2) e `billing → account` (fase 3).

### Como a regra é verificada

| Regra | Verificação |
|---|---|
| Toda tabela tem dono conhecido | `DatabaseBootstrapIT.todaTabelaTemUmDonoConhecido`: uma tabela nova sem dono declarado quebra o build |
| Sem FK entre módulos | `DatabaseBootstrapIT.nenhumaChaveEstrangeiraCruzaModulos`: lê `information_schema` e compara o dono das duas pontas de cada FK; lista explicitamente as FKs internas permitidas |
| Módulo não acessa classe interna de outro | `ApplicationModules.verify()` e regras ArchUnit em `ModularityTests` |
| Migrations aplicam do zero | `DatabaseBootstrapIT.flywayAplicaTodasAsMigrationsSemFalhas` e o smoke da CI sobre volume novo |

## Consequências

### Positivas

- Transações locais entre módulos continuam possíveis (uma conexão, um banco),
  o que permite reservar limite e faturar sem saga nem compensação.
- Extrair um módulo para outro serviço exige levar só as suas tabelas: não há
  FK a desfazer.
- Uma única instância para operar, migrar e fazer backup.

### Negativas

- Sem FK entre módulos, a integridade referencial entre eles depende do fluxo de
  eventos e das portas. Exemplo: `account.customer_id` não é garantido pelo
  banco; é garantido porque a conta só nasce de `CreditLimitApproved`.
- **Limitação explícita: não há schema nem usuário de banco por módulo.** O
  isolamento é verificado por teste e por convenção de código, não imposto pelo
  PostgreSQL. O usuário da aplicação consegue ler e escrever qualquer tabela;
  um SQL escrito no módulo errado só é pego por revisão, porque as regras de
  arquitetura verificam dependência entre classes, não o texto do SQL.
- Um módulo com carga muito maior que os outros disputa o mesmo banco.

## Alternativas descartadas

| Alternativa | Motivo |
|---|---|
| Schema e usuário PostgreSQL por módulo | isolamento imposto pelo banco, mas exige um datasource ou um `search_path` por módulo, migrations por schema e transações entre módulos com o mesmo usuário privilegiado; custo sem necessidade presente. Fica como evolução possível, não como decisão |
| Banco por módulo | perde a transação local entre `purchase`/`billing` e `account`; exigiria saga e compensação (ver ADR-001) |
| FK entre módulos | acopla o schema de um módulo ao de outro e impede extração futura |
