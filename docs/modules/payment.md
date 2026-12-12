# Módulo `payment`

## Responsabilidade

Nesta versão, **só registra a fatura a pagar** a partir do evento
`InvoiceClosed` do `billing`. O registro é idempotente pelo id da fatura.

> **Limitação explícita:** não há nenhuma regra de pagamento. Não existe
> recebimento, baixa de saldo, liberação de limite, vencimento, pagamento mínimo
> nem alocação. Nada disso foi inventado; entra quando houver requisito.

## Estrutura de pacotes

```
payment/
├── package-info.java     allowedDependencies = {"billing", "shared"}
├── domain/               PayableInvoice, InvalidPayableInvoiceException, sem Spring
├── application/          RegisterPayableInvoice (+Command), PayableInvoiceRepository,
│                         UnsupportedEventVersionException
└── infrastructure/       JdbcPayableInvoiceRepository, InvoiceClosedListener, configuração
```

Não publica API. Só `infrastructure.InvoiceClosedListener` conhece o `billing`,
e só pelo evento público (`soOAdapterDeEntradaDoPaymentConheceOBilling`).

## Fluxo

```mermaid
sequenceDiagram
    participant B as billing
    participant R as Event Publication Registry
    participant L as InvoiceClosedListener
    participant U as RegisterPayableInvoice
    B->>R: InvoiceClosed (mesma transação do fechamento)
    R-->>L: depois do commit, assíncrono, transação própria
    L->>U: comando com id, cliente, corte, total, quantidade, versão
    U->>U: valida versão, valor e campos
    U->>U: INSERT ... ON CONFLICT (invoice_id) DO NOTHING
```

## Validação na entrada

| Regra | Onde | Evento inválido |
|---|---|---|
| Versão conhecida (`1`) | `RegisterPayableInvoice` | `UnsupportedEventVersionException` |
| Total não negativo (zero é aceito: fatura vazia) | `PayableInvoice` | `InvalidPayableInvoiceException("amountDue")` |
| Quantidade de compras não negativa | `PayableInvoice` | `InvalidPayableInvoiceException("purchaseCount")` |
| Id da fatura e cliente presentes | `PayableInvoice` | `InvalidPayableInvoiceException` |
| Moeda ISO 4217 | tipo `Money` (`java.util.Currency`) | o evento não é construído nem desserializado (`InvalidFormatException`) |

**Evento inválido não grava nada.** A validação acontece antes do `INSERT`, a
exceção desfaz a transação do consumidor e a publicação fica `FAILED` no
registro, visível para inspeção. Um reenvio falha de novo, porque o evento
continua inválido. Não há fila de descarte nem política de abandono configurada
(ver [Event Publication Registry](event-publication-registry.md)).

## Idempotência

Chave: `payable_invoice.invoice_id` (chave primária).
`INSERT ... ON CONFLICT (invoice_id) DO NOTHING`, **nunca** `DO UPDATE`: a
reentrega do mesmo evento não duplica o registro nem altera o valor. Um evento
com o mesmo id e outro valor também não altera o que foi gravado; vale o
primeiro.

**Sabotagem feita para validar o teste:** com `DO UPDATE SET amount_due = ...`,
`reentregaDoMesmoEventoNaoDuplicaNemAlteraOValor` falhou (o valor passou para
`999.99`). Código restaurado.

## Persistência — migration V9

`db/migration/payment/V9__create_payable_invoice_table.sql`: uma linha por
fatura. Chave primária `invoice_id`, que é a chave de idempotência; nenhum outro
índice, porque nenhuma outra consulta existe. CHECKs: moeda com três letras
maiúsculas, valor ≥ 0, quantidade ≥ 0. Nenhuma FK para outros módulos.

## Testes

| Teste | Tipo | Prova |
|---|---|---|
| `PayableInvoiceTest` | unitário | valor zero aceito, negativo recusado, campos obrigatórios |
| `RegisterPayableInvoiceTest` | unitário | registro, reentrega sem duplicar nem alterar, versões 0 e 2 recusadas sem gravar, total negativo recusado sem gravar |
| `PaymentModuleIT` | módulo | `@ApplicationModuleTest` standalone, sem beans do `billing`: registro por evento, fatura vazia, reentrega (também com outro valor), versão desconhecida e total negativo deixam a publicação `FAILED` sem gravar, moeda fora da ISO 4217 não desserializa |
| `PaymentFlowIT` | integração | jornada real do cadastro à fatura a pagar; fechamento repetido não gera segundo registro; saldo e disponível não mudam |
