# Módulo `purchase`

## Responsabilidade

Autorizar compras contra o limite disponível da conta do titular. Usa **só a API
pública do `account`** (`AccountLimits`, `LimitReservation` e as exceções de
recusa). Regra ArchUnit: `purchaseSoConheceAApiRaizDoAccount`.

## Estrutura de pacotes

```
purchase/
├── package-info.java     allowedDependencies = {"account", "shared"}; sem API própria ainda
├── domain/               Purchase, PurchaseId, PurchaseStatus, sem Spring
├── application/          AuthorizePurchase, resultados e recusas, portas
└── infrastructure/       JdbcPurchaseRepository, configuração
```

## Autorização

`POST /purchases` exige `Idempotency-Key` (UUID). Após autorizar o dono do
cliente, `AuthorizePurchase.execute` opera numa única `@Transactional`:

1. monta `Money` (valor ou moeda inválidos: `InvalidMoneyException`) e a
   `Purchase` (valor ≤ 0: `InvalidPurchaseDataException`);
2. reivindica a chave, única por `(owner_subject, idempotency_key)`, com
   `INSERT ... ON CONFLICT DO NOTHING`;
3. se a chave já existe, compara cliente, valor e moeda: iguais devolvem o
   `purchaseId` original sem acessar a conta; diferentes geram conflito tipado;
4. se for nova, chama `AccountLimits.reserve` com o **id da compra como id da
   reserva**, e então grava a compra `AUTHORIZED`.

Chave, reserva e compra são confirmadas ou desfeitas juntas. A FK da chave para
a compra é diferida para permitir reivindicar a chave antes da reserva e gravar
a compra em seguida. O `ON CONFLICT DO NOTHING` evita abortar a transação no
replay concorrente; após aguardar a transação vencedora, a leitura seguinte
recupera a compra original. Se a compra for recusada, a reivindicação também é
revertida e a chave pode ser reutilizada.

A ordem de lock é sempre chave única e depois linha da conta (`SELECT FOR
UPDATE`). Uma repetição da mesma chave não chega a bloquear a conta.

| Situação | HTTP | Resultado |
|---|---|---|
| chave nova | 201 | compra autorizada e uma reserva |
| mesma chave e mesmos dados | 200 | mesmo `purchaseId`, sem novo efeito |
| mesma chave e cliente, valor ou moeda diferentes | 409 | `ProblemDetail` tipado (`KEY_CONFLICT`) |
| sem chave ou UUID inválido | 400 | nenhum efeito |

### Recusa

A recusa do `account` vira `PurchaseRefusedException` com `reason()`:

| Motivo | Origem |
|---|---|
| `INSUFFICIENT_AVAILABLE_LIMIT` | `InsufficientAvailableLimitException` |
| `ACCOUNT_NOT_FOUND` | `AccountNotFoundException` (limite ainda não aprovado ou evento ainda não processado) |
| `CURRENCY_MISMATCH` | `CurrencyMismatchException` |

**Sem efeito colateral:** compra recusada **não é gravada**, nenhuma reserva é
criada, e o reservado e o `updated_at` da conta não mudam. Outras falhas do
`account` não são traduzidas e chegam como vieram.

## Persistência — migration V6

`db/migration/purchase/V6__create_purchase_table.sql`: `purchase` com
`customer_id` sem FK, `amount NUMERIC(19,2) > 0`, `currency CHAR(3)` e
`status IN ('AUTHORIZED')`. Nenhum índice além da chave primária: ainda não há
consulta de compras.

## Testes

| Teste | Tipo | Prova |
|---|---|---|
| `PurchaseTest` | unitário | valor maior que zero, campos obrigatórios, igualdade |
| `AuthorizePurchaseTest` | unitário | reserva com o id da compra, cada recusa vira o motivo certo sem gravar, valor inválido não chega à conta, falha inesperada não é traduzida |
| `PurchaseAuthorizationIT` | integração | jornada real cliente → limite → conta → compra; valor exato do disponível; recusa por limite, moeda e conta inexistente sem efeito colateral; reserva e compra na mesma transação (presentes dentro, ausentes depois do rollback) |
| `PurchaseConcurrencyIT` | integração | threads reais: 2×600 em 1000 só uma passa (5 repetições); 10×150 em 1000 exatamente 6; 2×400 passam as duas; contas diferentes não se bloqueiam |
| `PurchaseIdempotencyIT` | integração HTTP + PostgreSQL | replay, 409 com dados diferentes, corrida da mesma chave, rollback da chave na recusa e isolamento por dono |

## Limitações

- Não há cancelamento, estorno nem liberação de reserva.
- A semântica de repetição direta de `AccountLimits.reserve` com o mesmo id e
  outro valor não é coberta pela chave HTTP desta fatia; esse critério da issue
  #12 continua pendente para o módulo `account`.
- HTTP desde a fase 4 (`POST /purchases`), autenticado por Bearer JWT e
  autorizado pelo dono da conta. Ver [API](../api.md).
- Compra recusada não deixa registro: não há trilha de tentativas recusadas.
- Não há evento publicado pela compra; o `billing` (fase 3) decidirá o que
  precisa consumir.
