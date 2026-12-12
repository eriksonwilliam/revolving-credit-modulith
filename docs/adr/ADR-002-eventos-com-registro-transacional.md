# ADR-002 — Eventos com registro transacional

- **Status:** aceito
- **Data:** 2026-12-11
- **Fase:** nasceu na fase 1 (módulo `customer`); a seção "Padrão adotado pelos
  módulos" foi acrescentada na fase 3 (`billing`).
- **Nome anterior do arquivo:** `ADR-002-persistencia-e-eventos-do-customer.md`.
  O arquivo foi renomeado porque a decisão deixou de ser só do `customer`.
- **Relacionado:** [ADR-000](ADR-000-stack.md), [ADR-003](ADR-003-banco-unico-com-fronteira-por-modulo.md),
  [módulo customer](../modules/customer.md),
  [Event Publication Registry](../modules/event-publication-registry.md)

## Padrão adotado pelos módulos

Toda comunicação assíncrona entre módulos segue as mesmas cinco regras. Elas
saíram da decisão original do `customer` (registrada abaixo, como histórico) e
foram repetidas sem exceção nas fases seguintes.

1. **O evento é publicado na transação do caso de uso** que mudou o estado.
   O Spring Modulith grava uma linha em `event_publication` por consumidor
   transacional, na mesma transação. Rollback apaga estado e publicação juntos.
2. **O consumidor é um `@ApplicationModuleListener`** no pacote
   `infrastructure` do módulo que reage: assíncrono, depois do commit, na sua
   própria transação. Falha deixa a publicação `FAILED` para reenvio.
3. **Todo consumidor é idempotente**, porque a entrega é *pelo menos uma vez*.
   A idempotência é garantida pelo banco (`INSERT ... ON CONFLICT DO NOTHING`
   sobre uma chave natural), não por memória da aplicação.
4. **O evento é um `record` na raiz do módulo publicador**, com `version`,
   `occurredAt`, identificadores e, quando há dinheiro, `Money`. Não carrega
   dados pessoais.
5. **O consumidor só conhece a API raiz do publicador**: nunca a tabela, o
   domínio ou o repositório dele.

| Fase | Publicador → evento | Consumidor | Chave de idempotência |
|---|---|---|---|
| 1 | `customer` → `CustomerRegistered` | `creditline.infrastructure.CustomerRegisteredListener` (abre linha `PENDING`) | `credit_line.customer_id` |
| 1 | `creditline` → `CreditLimitApproved` | `account.infrastructure.CreditLimitApprovedListener` (abre a conta) | `account.customer_id` e `account.credit_line_id` |
| 3 | `billing` → `InvoiceClosed` | `payment.infrastructure.InvoiceClosedListener` (registra a fatura a pagar) | id da fatura |

Na fase 2 a comunicação `purchase` → `account` é **síncrona**, pela porta
pública `AccountLimits`, porque a reserva precisa recusar a compra na mesma
transação; não há evento. Na fase 3 o `billing` usa a porta pública
`AccountBilling` do `account` da mesma forma, e só o resultado do fechamento
vira evento.

---

## Histórico: decisão original da fase 1 (`customer`)

O texto abaixo é o ADR como foi aceito na fase 1, sem alteração de conteúdo.

## Contexto

O `customer` é o primeiro módulo com domínio, persistência e evento. As escolhas
feitas aqui viram o padrão dos próximos seis módulos:

1. como persistir sem contaminar o domínio;
2. quem é dono do schema do registro de eventos do Spring Modulith;
3. como garantir que gravar o cliente e publicar o evento sejam atômicos;
4. se o módulo expõe HTTP agora.

O ADR-000 deixou em aberto a escolha entre JPA e JDBC para "a primeira fase com
persistência".

## Decisões

### 1. Spring JDBC (`JdbcClient`) em vez de JPA

O adapter `JdbcCustomerRepository` escreve SQL parametrizado e mapeia
`ResultSet` → agregado com `Customer.restore`.

- O agregado é imutável na identidade e tem invariantes no construtor; mapear
  para uma entidade JPA exigiria uma segunda classe mutável com construtor
  vazio, ou anotações no domínio.
- Duplicidade aparece **no insert** como `DuplicateKeyException`. Com JPA ela
  só aparece no flush, longe do ponto onde pode ser traduzida.
- `spring-boot-starter-jdbc` já estava no projeto: nenhuma dependência nova.
- Custo: mapeamento manual por tabela. Aceitável para agregados pequenos;
  reavaliar se um módulo tiver grafo de objetos grande.

### 2. Flyway é dono do schema do registro de eventos

`spring-modulith-starter-jdbc` (única dependência nova) traz o registro. A
tabela `event_publication` é criada pela migration V3 com o DDL oficial V2
copiado sem alteração do jar `spring-modulith-events-jdbc:2.2.0`. A
inicialização automática do Modulith fica desligada (já é o padrão da 2.2.0).

| Opção | Prós | Contras |
|---|---|---|
| A: `schema-initialization.enabled=true` | zero SQL no projeto | schema fora do histórico do Flyway; `CREATE TABLE IF NOT EXISTS` não migra estrutura antiga numa atualização |
| **B: migration Flyway com DDL oficial** | um único histórico de schema; mudança de versão do Modulith vira migration explícita e revisável | copiar o DDL a cada mudança de estrutura |

Escolhida B: "o Flyway é a fonte de verdade" (ADR-000). Não é uma tabela
própria substituindo o registro: é a estrutura oficial, aplicada pela
ferramenta de migração do projeto.

### 3. Atomicidade pela transação do caso de uso

`CreateCustomer.execute` é `@Transactional`: grava o cliente e publica os
eventos que o agregado registrou. O Modulith insere as publicações na mesma
transação. Comprovado por teste: dentro da transação existe uma publicação;
depois do rollback, nem ela nem o cliente.

O agregado **registra** o evento (`Customer.register` → `pullDomainEvents`) e
a aplicação **publica**: o domínio decide o que aconteceu sem conhecer o
mecanismo de publicação.

`republish-outstanding-events-on-restart=true` por padrão, para que uma
publicação pendente seja retomada quando a aplicação volta. Consequência:
consumidores precisam ser idempotentes (já seriam, pela entrega *pelo menos uma
vez*).

### 4. Sem HTTP nesta etapa

A missão pediu dois casos de uso, e eles são validados pelos testes de
integração contra PostgreSQL real. Expor HTTP agora exigiria também OpenAPI em
`/docs` (padrão do projeto) e mapeamento de erros na borda — escopo maior que o
pedido. Entra numa etapa própria.

Atualização (fase 4): a API HTTP entrou com a issue #5, com OpenAPI em `/docs`
e erros em `ProblemDetail`. Ver [docs/api.md](../api.md).

### 5. Migrations numa pasta por dono, numeração global

`db/migration/customer/V2__...` e `db/migration/modulith/V3__...`. O Flyway
varre subpastas de `classpath:db/migration`, então a numeração continua única e
a ordem é determinística, mas cada arquivo fica junto do seu dono. Sem FK entre
tabelas de módulos diferentes.

## Consequências

### Positivas

- Domínio sem nenhuma dependência de framework, verificado por regra ArchUnit
  no build.
- Cobertura de 100% de linhas e branches com código real (185 linhas, 40
  branches), sem novas exclusões.
- Falhas na gravação, na publicação e na transação comprovadamente não deixam
  cliente sem evento nem evento sem cliente.
- O próximo módulo consome `CustomerRegistered` com `@ApplicationModuleListener`
  sem tocar em classes internas do `customer`.

### Negativas

- O registro só existe quando há consumidor transacional; até o `creditline`,
  a tabela `event_publication` fica vazia em produção.
- Não há retry automático de publicações com falha enquanto a aplicação roda;
  a política fica para o primeiro consumidor real.
- Atualizações do Spring Modulith exigem conferir o DDL oficial manualmente.
- SQL escrito à mão em cada adapter.

## Alternativas descartadas

| Alternativa | Motivo |
|---|---|
| Spring Data JPA | entidade espelho ou anotações no domínio; duplicidade detectada só no flush |
| Spring Data JDBC | exige anotações ou convenções de mapeamento no agregado, ou um modelo de persistência separado; `JdbcClient` resolve com menos peças para um agregado |
| Outbox próprio | o Spring Modulith já fornece o registro de publicações; reimplementar seria duplicar |
| Publicar o evento depois do commit (`TransactionSynchronization`) | perderia o evento se a aplicação caísse entre o commit e a publicação |
| Evento com nome, e-mail e documento | espalharia dados pessoais pelo registro e acoplaria consumidores ao modelo interno |
