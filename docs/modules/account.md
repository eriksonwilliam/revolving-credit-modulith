# Módulo `account`

## Responsabilidade

Conta rotativa do titular: limite total, saldo devedor e limite reservado. Abre
a conta quando o limite é aprovado, reserva limite para quem pede pela porta
publicada `AccountLimits`, fatura o ciclo pela porta publicada
`AccountBilling` e baixa pagamentos pela porta publicada `AccountPayments`.

**Disponível = limite total − saldo devedor − reservado, nunca negativo.**

Desde a fase 3, o faturamento de um ciclo move a soma das reservas do ciclo do
reservado para o saldo devedor. O disponível não muda.

Desde a fase 4, o pagamento reduz o saldo devedor e libera o mesmo valor no
disponível.

> **Limitações explícitas:** não há saldo credor (pagamento acima do saldo é
> recusado), encargos nem liberação ou cancelamento de reserva.

## Estrutura de pacotes

```
account/
├── package-info.java                      allowedDependencies = {"creditline", "shared"}
├── AccountLimits.java                     API: porta de reserva de limite
├── LimitReservation.java                  API: pedido (reservationId, customerId, Money)
├── AccountNotFoundException.java          API: cliente sem conta
├── InsufficientAvailableLimitException.java API: valor acima do disponível
├── AccountBilling.java                    API: porta de faturamento do ciclo
├── BilledCycle.java, BilledReservation.java API: resultado do faturamento
├── CycleAlreadyBilledException.java       API: corte não posterior ao último faturado
├── AccountPayments.java, BalancePayment.java API: porta e pedido de baixa de pagamento
├── PaymentExceedsOutstandingBalanceException.java API: pagamento acima do saldo devedor
├── domain/                                Account, AccountId, Reservation, sem Spring
├── application/                           OpenAccount, ReserveLimit (AccountLimits), BillCycle (AccountBilling), portas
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
    participant B as billing
    participant F as BillCycle (AccountBilling)
    B->>F: bill(customerId, cycleEnd) dentro da transação do fechamento
    F->>F: SELECT ... FOR UPDATE na conta; reservas abertas antes do corte; reservado → saldo; marca reservas
```

## Modelo de domínio

### Agregado `Account`

| Campo | Regra |
|---|---|
| `id` | `AccountId` (UUID gerado pela aplicação) |
| `customerId`, `creditLineId` | identificadores publicados em `CreditLimitApproved` |
| `totalLimit` | `Money` maior que zero |
| `outstandingBalance` | `Money` ≥ 0; nasce `0.00` e só cresce no faturamento |
| `reserved` | `Money` ≥ 0 |
| moeda | a mesma para os três valores |
| `available()` | `totalLimit - outstandingBalance - reserved`, nunca negativo |
| `createdAt` / `updatedAt` | `updatedAt` nunca anterior a `createdAt` e nunca retrocede |
| `lastBilledCycleEnd` | vazio até o primeiro faturamento; cada corte novo é posterior ao anterior |

`reserve(reservationId, amount, now)` exige valor maior que zero
(`InvalidAccountDataException`), lança `CurrencyMismatchException` se a moeda
não for a da conta e `InsufficientAvailableLimitException` se o valor for maior
que o disponível. O valor exato do disponível passa. Devolve a `Reservation`
registrada.

`bill(cycleEnd, reservations, now)` recebe as reservas abertas anteriores ao
corte, soma (sem multiplicação nem percentual), move a soma do reservado para o
saldo e registra o corte. Lança `CycleAlreadyBilledException` se o corte não
for posterior ao último faturado, e `InvalidAccountDataException` se uma reserva
for de outra conta, não for anterior ao corte ou se a soma passar do reservado.
Lista vazia fatura `0.00` e registra o corte.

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

## API publicada: `AccountBilling`

```java
BilledCycle bill(UUID customerId, Instant cycleEnd);
```

- **Precisa de transação existente** (`Propagation.MANDATORY`), como a reserva:
  o faturamento só existe junto com a fatura de quem chama.
- **Corte exclusivo:** entram as reservas abertas com `created_at < cycleEnd`.
  Cada reserva é faturada uma única vez (`billed_cycle_end` preenchido uma vez).
- O corte no futuro é recusado por quem chama (o `billing`, com o próprio
  relógio). O `account` garante só que o corte é posterior ao último faturado.
- Erros: `AccountNotFoundException`, `CycleAlreadyBilledException`.

## API publicada: `AccountPayments`

```java
void applyPayment(BalancePayment payment);   // paymentId, customerId, Money
```

- **Precisa de transação existente** (`Propagation.MANDATORY`), com o mesmo
  lock da conta.
- Saldo devedor − valor; disponível + valor. Valor maior que o saldo devedor:
  `PaymentExceedsOutstandingBalanceException`, sem efeito.
- Cada pagamento é gravado em `account_payment` com o id do pagamento como
  chave primária (migration V10): o mesmo pagamento nunca é aplicado duas vezes,
  mesmo que quem chama erre (`pagamentoPelaPortaPublicaBaixaOSaldoELiberaLimite`).

## Consulta HTTP

`GET /accounts/{customerId}` (fase 4) usa `FindAccount`, que lê a conta **sem
lock** (`findByCustomerId`): a consulta não espera nem bloqueia reservas,
faturamentos e pagamentos. Conta inexistente: 404. Ver [API](../api.md).

## Concorrência: lock pessimista

A reserva lê a conta com `SELECT ... FOR UPDATE`. Uma segunda reserva da mesma
conta espera a primeira terminar a transação e decide sobre o disponível já
atualizado.

| | Lock pessimista (escolhido) | Controle otimista (versão) |
|---|---|---|
| Duas compras que cabem juntas | as duas passam | a segunda pode falhar só por colisão de versão |
| Duas compras que não cabem | uma passa, a outra é recusada por limite | idem, ou falha por colisão |
| Custo | espera pelo lock na mesma conta; contas diferentes não se bloqueiam | nenhuma espera, mas retry no chamador |

O faturamento usa o **mesmo lock**. Enquanto ele é mantido nenhuma reserva nova
entra na conta, então as reservas lidas são exatamente as marcadas como
faturadas. Uma reserva que espera o faturamento recebe, ao obter o lock, um
instante posterior ao corte e cai no ciclo seguinte.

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

## Persistência — migration V7

`db/migration/account/V7__add_cycle_billing_to_account.sql`:

- `account.last_billed_cycle_end`: último corte faturado (nulo até o primeiro).
- `account_limit_reservation.billed_cycle_end`: corte em que a reserva foi
  faturada; CHECK `billed_cycle_end > created_at` (corte exclusivo).
- Índice parcial `account_limit_reservation_unbilled_idx (account_id, created_at)
  WHERE billed_cycle_end IS NULL`: serve à leitura e à marcação do faturamento.

## Testes

| Teste | Tipo | Prova |
|---|---|---|
| `AccountTest` | unitário | disponível, valor exato, recusa sem alterar a conta, saldo consome disponível, reservas sucessivas nunca passam do limite, moeda, invariantes de restauração; faturamento move reservado para saldo sem mudar o disponível, corte exclusivo, corte repetido ou anterior recusado, propriedade com 200 sequências aleatórias de reservas e faturamentos (saldo + reservado = soma das reservas) |
| `AccountUseCasesTest` | unitário | abertura idempotente por linha e por cliente, reserva grava conta e reserva, recusas não gravam nada, faturamento marca cada reserva uma vez |
| `AccountModuleIT` | módulo | `@ApplicationModuleTest` standalone: `CreditLimitApproved` abre conta, reentrega não abre segunda, reserva duplicada com mesmo ID e valor diferente falha e reverte a atualização da conta, reserva e faturamento pelas portas públicas, `MANDATORY` fora de transação, reserva posterior ao corte fica para o ciclo seguinte |
| `PurchaseAuthorizationIT`, `PurchaseConcurrencyIT` | integração | ver [módulo purchase](purchase.md) |
