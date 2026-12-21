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
├── application/          AuthorizePurchase, PurchaseRefusedException, portas
└── infrastructure/       JdbcPurchaseRepository, configuração
```

## Autorização

`AuthorizePurchase.execute(AuthorizePurchaseCommand(customerId, amount, currency))`,
numa única `@Transactional`:

1. monta `Money` (valor ou moeda inválidos: `InvalidMoneyException`) e a
   `Purchase` (valor ≤ 0: `InvalidPurchaseDataException`);
2. chama `AccountLimits.reserve` com o **id da compra como id da reserva**;
3. grava a compra `AUTHORIZED`.

Reserva e compra são confirmadas ou desfeitas juntas. Se a gravação da compra
falhar, a reserva é desfeita. Se a reserva for recusada, nada é gravado.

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

## Limitações

- Não há chave de idempotência vinda de quem chama: repetir a chamada cria
  outra compra e outra reserva.
- Não há cancelamento, estorno nem liberação de reserva.
- HTTP desde a fase 4 (`POST /purchases`), autenticado por Bearer JWT e
  autorizado pelo dono da conta, mas sem chave de idempotência (issue #12). Ver
  [API](../api.md).
- Compra recusada não deixa registro: não há trilha de tentativas recusadas.
- Não há evento publicado pela compra; o `billing` (fase 3) decidirá o que
  precisa consumir.
