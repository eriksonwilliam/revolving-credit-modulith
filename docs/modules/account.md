# Módulo `account`

## Responsabilidade

Conta rotativa do titular: limite total, saldo devedor e limite reservado. Abre
a conta quando o limite é aprovado e reserva limite para quem pede pela porta
publicada `AccountLimits`.

**Disponível = limite total − saldo devedor − reservado, nunca negativo.**

> **Limitação explícita desta fase:** o saldo devedor nasce zerado e **nenhuma
> operação o altera**. A reserva não vira saldo. Quem transforma reserva em
> saldo é o `billing`, no fechamento de fatura (fase 3). Também não há
> liberação nem cancelamento de reserva.

## Estrutura de pacotes

```
account/
├── package-info.java                      allowedDependencies = {"creditline", "shared"}
├── AccountLimits.java                     API: porta de reserva de limite
├── LimitReservation.java                  API: pedido (reservationId, customerId, Money)
├── AccountNotFoundException.java          API: cliente sem conta
├── InsufficientAvailableLimitException.java API: valor acima do disponível
├── domain/                                Account, AccountId, Reservation, sem Spring
├── application/                           OpenAccount, ReserveLimit (implementa AccountLimits), portas
└── infrastructure/                        JdbcAccountRepository, CreditLimitApprovedListener, configuração
```

Só `infrastructure.CreditLimitApprovedListener` conhece o `creditline`, e só pelo
evento público. Regra ArchUnit: `soOAdapterDeEntradaDoAccountConheceOCreditline`.

## Fluxo

```mermaid
sequenceDiagram
    participant CL as creditline
    participant R as Event Publication Registry
    participant L as CreditLimitApprovedListener
    participant P as purchase
    participant A as ReserveLimit (AccountLimits)
    CL->>R: CreditLimitApproved (mesma transação da aprovação)
    R-->>L: depois do commit, assíncrono
    L->>L: OpenAccount: conta com limite, saldo 0, reservado 0 (idempotente)
    P->>A: reserve(LimitReservation) dentro da transação da compra
    A->>A: SELECT ... FOR UPDATE na conta; valida disponível; grava conta e reserva
```

## Modelo de domínio

### Agregado `Account`

| Campo | Regra |
|---|---|
| `id` | `AccountId` (UUID gerado pela aplicação) |
| `customerId`, `creditLineId` | identificadores publicados em `CreditLimitApproved` |
| `totalLimit` | `Money` maior que zero |
| `outstandingBalance` | `Money` ≥ 0; nasce `0.00` e não muda nesta fase |
| `reserved` | `Money` ≥ 0 |
| moeda | a mesma para os três valores |
| `available()` | `totalLimit - outstandingBalance - reserved`, nunca negativo |
| `createdAt` / `updatedAt` | `updatedAt` nunca anterior a `createdAt` e nunca retrocede |

`reserve(reservationId, amount, now)` exige valor maior que zero
(`InvalidAccountDataException`), lança `CurrencyMismatchException` se a moeda
não for a da conta e `InsufficientAvailableLimitException` se o valor for maior
que o disponível. O valor exato do disponível passa. Devolve a `Reservation`
registrada.

## API publicada: `AccountLimits`

```java
void reserve(LimitReservation reservation);
```

- **Precisa de transação existente** (`Propagation.MANDATORY`). Chamada fora de
  transação lança `IllegalTransactionStateException`. Assim a reserva só existe
  se o registro de quem pediu também existir.
- `reservationId` é definido por quem pede. A compra usa o próprio id, e a
  chave primária de `account_limit_reservation` impede gravar a mesma reserva
  duas vezes.

## Concorrência: lock pessimista

A reserva lê a conta com `SELECT ... FOR UPDATE`. Uma segunda reserva da mesma
conta espera a primeira terminar a transação e decide sobre o disponível já
atualizado.

| | Lock pessimista (escolhido) | Controle otimista (versão) |
|---|---|---|
| Duas compras que cabem juntas | as duas passam | a segunda pode falhar só por colisão de versão |
| Duas compras que não cabem | uma passa, a outra é recusada por limite | idem, ou falha por colisão |
| Custo | espera pelo lock na mesma conta; contas diferentes não se bloqueiam | nenhuma espera, mas retry no chamador |

Recusa espúria numa compra que cabia no limite seria um erro visível ao
titular, então o lock vale a espera. A transação é curta: um `SELECT`, um
`UPDATE` e dois `INSERT`., dentro da transação da compra.

Provas em `PurchaseConcurrencyIT`, com threads reais liberadas juntas por um
latch:

- duas compras de 600 com limite de 1000: só uma passa (repetido 5 vezes);
- dez compras de 150 com limite de 1000: exatamente 6 passam, o reservado fica
  em 900 e é igual à soma das compras e das reservas;
- duas compras de 400 com limite de 1000: as duas passam;
- contas diferentes não se bloqueiam.

**Sabotagem feita para validar o teste:** sem o `FOR UPDATE`, 7 das 8 execuções
de `PurchaseConcurrencyIT` falharam (as duas compras passavam e o limite era
ultrapassado). Com o lock, todas passam.

## Persistência — migration V5

`db/migration/account/V5__create_account_tables.sql`:

- `account`: `UNIQUE (customer_id)` (atende o lock da reserva e a abertura
  idempotente) e `UNIQUE (credit_line_id)` (chave de idempotência da abertura).
  Uma única coluna `currency` para os três valores. CHECKs: limite > 0, saldo e
  reservado ≥ 0, `total_limit - outstanding_balance - reserved_amount >= 0`.
- `account_limit_reservation`: uma linha por reserva, com FK para `account`
  **dentro do módulo** (permitida; a regra é não cruzar módulos).
- Nenhuma FK para tabelas de outros módulos (`DatabaseBootstrapIT`).

Abertura idempotente: `INSERT ... ON CONFLICT DO NOTHING`, sem alvo, cobrindo
as duas unicidades.

## Testes

| Teste | Tipo | Prova |
|---|---|---|
| `AccountTest` | unitário | disponível, valor exato, recusa sem alterar a conta, saldo consome disponível, reservas sucessivas nunca passam do limite, moeda, invariantes de restauração |
| `AccountUseCasesTest` | unitário | abertura idempotente por linha e por cliente, reserva grava conta e reserva, recusas não gravam nada |
| `AccountModuleIT` | módulo | `@ApplicationModuleTest` standalone: `CreditLimitApproved` abre conta, reentrega não abre segunda, reserva pela porta pública, `MANDATORY` fora de transação |
| `PurchaseAuthorizationIT`, `PurchaseConcurrencyIT` | integração | ver [módulo purchase](purchase.md) |
