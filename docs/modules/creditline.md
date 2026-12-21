# Módulo `creditline`

## Responsabilidade

Concessão do limite de crédito do titular. O módulo abre uma linha pendente
quando um cliente é cadastrado e a aprova com o valor informado por quem chama,
publicando [`CreditLimitApproved`](#evento-creditlimitapproved).

Decisões de arquitetura no [ADR-001](../adr/ADR-001-monolito-modular.md).

## Estrutura de pacotes

```
creditline/
├── package-info.java          @ApplicationModule(allowedDependencies = {"customer", "shared"})
├── CreditLimitApproved.java   API pública: único tipo visível a outros módulos
├── domain/                    agregado CreditLine, sem Spring
├── application/               casos de uso OpenCreditLine e ApproveCreditLimit, portas
└── infrastructure/            JdbcCreditLineRepository, CustomerRegisteredListener, configuração
```

Só `infrastructure.CustomerRegisteredListener` conhece o `customer`, e só pelo
evento público `CustomerRegistered`. Domínio e aplicação recebem o cliente como
`UUID`. Regra ArchUnit: `soOAdapterDeEntradaDoCreditlineConheceOCustomer`.

## Fluxo

```mermaid
sequenceDiagram
    participant C as customer
    participant R as Event Publication Registry
    participant L as CustomerRegisteredListener
    participant A as ApproveCreditLimit
    C->>R: CustomerRegistered (mesma transação do cadastro)
    R-->>L: depois do commit, assíncrono
    L->>L: OpenCreditLine: credit_line PENDING (idempotente)
    A->>A: valor informado por quem chama
    A->>R: CreditLimitApproved (mesma transação da aprovação)
```

## Modelo de domínio

### Agregado `CreditLine`

| Campo | Regra |
|---|---|
| `id` | `CreditLineId` (UUID gerado pela aplicação) |
| `customerId` | UUID do cliente, como publicado em `CustomerRegistered` |
| `status` | `PENDING` ou `APPROVED` |
| `approvedLimit` | `Money` maior que zero; só existe em `APPROVED` |
| `approvedAt` | só existe em `APPROVED`; não anterior a `createdAt` |
| `createdAt` / `updatedAt` | `updatedAt` nunca anterior a `createdAt` e nunca retrocede |
| `version` | token de concorrência otimista; nunca negativo |

Métodos: `open` (linha pendente, sem evento), `approve` (uma única vez; registra
`CreditLimitApproved`), `restore` (reconstrução sem evento) e
`pullDomainEvents`.

Erros: `InvalidCreditLineDataException` (dado inválido, com `field()`),
`CreditLineStateException` (segunda aprovação).

### `Money` (módulo `shared`)

`BigDecimal` normalizado para escala 2 com `HALF_EVEN` e moeda
`java.util.Currency` (ISO 4217). `10`, `10.0` e `10.00` são iguais. Código de
moeda só em três letras maiúsculas e existente no ISO 4217. Erros:
`InvalidMoneyException`.

## Operações disponíveis

| Caso de uso | Entrada | Saída | Erros |
|---|---|---|---|
| `OpenCreditLine` (chamado pelo listener) | `customerId` | `true` se abriu, `false` se já existia | — |
| `ApproveCreditLimit` | `ApproveCreditLimitCommand(customerId, amount, currency)` | id da linha | `InvalidMoneyException`, `CreditLineNotFoundException`, `CreditLineStateException`, `InvalidCreditLineDataException`, `ConcurrentCreditLineUpdateException` |

HTTP desde a fase 4: `POST /customers/{customerId}/credit-limit` (ver [API](../api.md)).

## Persistência — migration V4

`db/migration/creditline/V4__create_credit_line_table.sql`:

- `customer_id UUID NOT NULL` **sem FK** para `customer`;
- `UNIQUE (customer_id)`: atende o `ON CONFLICT` da abertura idempotente e a
  busca por cliente na aprovação;
- `approved_limit_amount NUMERIC(19,2)` + `approved_limit_currency CHAR(3)`;
- CHECKs repetem as invariantes: `PENDING` sem limite nem data, `APPROVED` com
  limite maior que zero e data, moeda em três maiúsculas, `version >= 0`.

Concorrência: `UPDATE ... SET version = version + 1 WHERE id = :id AND
version = :lida`. Zero linhas atualizadas viram
`ConcurrentCreditLineUpdateException`, e a transação, incluindo a publicação, é
desfeita.

## Evento `CreditLimitApproved`

```java
public record CreditLimitApproved(UUID creditLineId, UUID customerId, Money approvedLimit,
        Instant occurredAt, int version)
```

| Campo | Significado |
|---|---|
| `creditLineId` | linha aprovada |
| `customerId` | cliente |
| `approvedLimit` | limite aprovado (`Money`) |
| `occurredAt` | instante da aprovação, UTC |
| `version` | versão do contrato; hoje `1` |

Evolução só aditiva; mudança incompatível vira nova `version`. O evento é
serializado em JSON no registro, e o reenvio o desserializa. Isso é coberto
por `falhaDoConsumidorMantemAAprovacaoEPermiteReenvio`.

## Testes

| Teste | Tipo | Prova |
|---|---|---|
| `MoneyTest` | unitário | escala 2, `HALF_EVEN`, igualdade independente da escala de entrada, idempotência da normalização, moeda ISO |
| `CreditLineTest` | unitário | invariantes, aprovação única, limite positivo, relógio não retrocede, restauração coerente |
| `CreditLimitApprovedTest` | unitário | contrato e versão |
| `OpenCreditLineTest`, `ApproveCreditLimitTest` | unitário | casos de uso com fakes; nada publicado em erro |
| `JdbcCreditLineRepositoryIT` | integração | ida e volta no PostgreSQL, `NUMERIC(19,2)`, unicidade por cliente, versão desatualizada, CHECKs |
| `CreditLineEventFlowIT` | integração | cadastro → linha `PENDING` por evento; reentrega idempotente; aprovação → `CreditLimitApproved` no registro; rollback; falha do consumidor e reenvio; aprovações simultâneas |
| `CreditLineModuleIT` | módulo | `@ApplicationModuleTest` standalone com `Scenario`, sem beans do `customer` |
| `ModularityTests` | arquitetura | grafo de dependências, API restrita ao evento, camadas, forma do `shared` |
| `DatabaseBootstrapIT` | integração | V1 a V4 aplicadas, toda tabela com dono, nenhuma FK entre módulos |

## Limitações

Ver [ADR-001 — Limitações conhecidas](../adr/ADR-001-monolito-modular.md#limitações-conhecidas).
Em resumo: sem política de crédito, sem revisão de limite, sem reação à
inativação do cliente; autorização restrita ao dono do cliente, sem papéis nem
escopos de operador (issue #12).
