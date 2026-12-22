# Módulo `payment`

## Responsabilidade

1. Registra a fatura a pagar a partir do tópico `invoice-closed.v1` (grupo
   `payment`), de forma idempotente pelo id da fatura.
2. Recebe pagamentos, totais ou parciais, sobre a fatura a pagar. Cada
   pagamento reduz o saldo devedor da conta pela API pública do `account`
   (`AccountPayments`), **na mesma transação**: o disponível sobe pelo valor
   pago.
3. Publica `PaymentApplied` a cada pagamento novo.

> **Limitações explícitas:** não há saldo credor (pagamento acima do saldo da
> fatura é recusado), vencimento, pagamento mínimo, juros, multa nem alocação
> entre faturas. Nada disso está nas issues; entra quando houver requisito.

## Estrutura de pacotes

```
payment/
├── package-info.java     allowedDependencies = {"billing", "account", "shared"}
├── PaymentApplied        evento público (versão 1)
├── domain/               PayableInvoice, PayableInvoiceStatus, InvoicePayment,
│                         PaymentExceedsInvoiceBalanceException, InvalidPayableInvoiceException
├── application/          PayInvoice (+Command, PaymentResult), RegisterPayableInvoice,
│                         portas PayableInvoiceRepository, InvoicePaymentRepository,
│                         RejectedEventRepository, PaymentIdGenerator; erros tipados
│                         PayableInvoiceNotFoundException, PaymentKeyConflictException
└── infrastructure/       adapters JDBC, InvoiceClosedListener Kafka, configuração;
                          web/ com PaymentController e PaymentErrorHandler
```

O `payment` só conhece a API raiz do `account` (`AccountPayments`,
`BalancePayment`, `PaymentExceedsOutstandingBalanceException`) e o evento
público do `billing`. ModularityTests verifica isso com
`paymentSoConheceAApiRaizDoAccount`, `soOAdapterDeEntradaDoPaymentConheceOBilling`
e `paymentPublicaSoOEventoDePagamento`.

## Pagamento

```mermaid
sequenceDiagram
    participant C as chamador
    participant P as PayInvoice
    participant K as invoice_payment
    participant F as payable_invoice
    participant A as account (AccountPayments)
    participant R as Event Publication Registry
    C->>P: chave, fatura, valor, moeda
    P->>P: Money.ofExact (no máximo 2 casas, |valor| < 10^17)
    P->>K: INSERT ... ON CONFLICT (idempotency_key) DO NOTHING
    alt chave já usada
        P->>K: lê o pagamento original
        P-->>C: mesmos dados: resultado original (replayed); outros dados: PaymentKeyConflictException
    else chave nova
        P->>F: SELECT ... FOR UPDATE
        P->>P: PayableInvoice.pay (recusa acima do saldo)
        P->>A: applyPayment (trava a conta, reduz o saldo devedor)
        P->>F: UPDATE amount_paid
        P->>R: PaymentApplied
    end
```

Tudo acontece numa transação. Qualquer erro tipado desfaz a reserva da chave,
a baixa na conta e a publicação: o pagamento recusado não deixa efeito.

### Ordem de locks

`invoice_payment` (chave) → `payable_invoice` (linha) → `account` (linha).
O `billing` trava a chave da fatura e depois a conta; a compra trava só a
conta. Nenhum caminho trava a conta antes de uma linha do `payment`, então não
há ciclo de espera entre os módulos.

### Status da fatura a pagar

| `amount_paid` | Status |
|---|---|
| zero | `OPEN` |
| maior que zero e menor que o devido | `PARTIALLY_PAID` |
| igual ao devido | `PAID` |

### Erros tipados

| Situação | Exceção | Efeito |
|---|---|---|
| Mais de 2 casas decimais ou módulo ≥ 10^17 | `InvalidMoneyException` (`shared`) | nenhum |
| Valor zero ou negativo | `InvalidPayableInvoiceException("amount")` | nenhum |
| Fatura não registrada | `PayableInvoiceNotFoundException` | nenhum |
| Valor acima do saldo da fatura (inclui fatura quitada) | `PaymentExceedsInvoiceBalanceException` | nenhum |
| Mesma chave com outra fatura, valor ou moeda | `PaymentKeyConflictException` | nenhum |
| Valor acima do saldo devedor da conta | `PaymentExceedsOutstandingBalanceException` (`account`) | nenhum |

O último caso não acontece pela regra atual, porque o saldo da fatura nunca
passa do que foi faturado na conta, mas o `account` protege a própria
invariante.

## Idempotência do pagamento

A chave é obrigatória e vem de quem chama. A unicidade está no banco
(`invoice_payment_idempotency_key_uk`), não numa leitura prévia: dois pedidos
simultâneos com a mesma chave disputam o mesmo `INSERT ... ON CONFLICT DO
NOTHING`, e só um deles vence. O perdedor espera o commit do vencedor, lê o
pagamento original e devolve o mesmo resultado, com `replayed = true`, ou
recusa com `PaymentKeyConflictException` se os dados diferem.

**Sabotagens feitas para validar os testes** (código restaurado depois de cada
uma, `git diff` vazio):

1. Trocar o `ON CONFLICT DO NOTHING` por "procura a chave, depois insere":
   `mesmaChaveEmPedidosSimultaneosBaixaUmaVezSo` falhou 5 de 5 vezes, com
   `duplicate key value violates unique constraint "invoice_payment_idempotency_key_uk"`.
2. Ignorar o resultado da reserva da chave em `PayInvoice` (tratar a repetição
   como pagamento novo): `mesmaChaveComMesmosDadosNaoBaixaDuasVezes` falhou com
   `PaymentExceedsInvoiceBalanceException`, porque a repetição tentou baixar de
   novo, e `mesmaChaveComOutrosDadosEhRecusadaSemEfeito` falhou porque o
   conflito deixou de ser detectado.

## HTTP

`POST /payments` com o cabeçalho `Idempotency-Key` (201 pagamento novo, 200
repetição) e `GET /payable-invoices/{invoiceId}`, que usa `FindPayableInvoice`
e lê a fatura **sem lock**. Erros: 400 entrada inválida, 404 fatura
inexistente, 409 chave com outros dados, 422 acima do saldo ou outra moeda. Ver
[API](../api.md).

## Registro da fatura a pagar

`InvoiceClosedListener` (Kafka, grupo `payment`) → `RegisterPayableInvoice` →
`INSERT ... ON CONFLICT (invoice_id) DO NOTHING`, **nunca** `DO UPDATE`: a
reentrega do mesmo evento não duplica o registro nem altera o valor; vale o
primeiro.

Sabotagem da fase 3: com `DO UPDATE SET amount_due = ...`,
`reentregaDoMesmoEventoNaoDuplicaNemAlteraOValor` falhou.

### Evento inválido: recusa auditável

| Regra | Onde | Motivo gravado |
|---|---|---|
| Versão conhecida (`1`) | `RegisterPayableInvoice` | versão não suportada |
| Total não negativo (zero é aceito: fatura vazia) | `PayableInvoice` | `amountDue` |
| Quantidade de compras não negativa | `PayableInvoice` | `purchaseCount` |
| Cliente presente | `PayableInvoice` | campo ausente |
| Moeda ISO 4217 | `Money.ofExact` no adapter | falha de consumo; após quatro tentativas vai para `invoice-closed.v1.payment.DLT` |

Um evento que desserializa mas é inválido **não grava a fatura**: grava uma
linha em `payment_rejected_event` (tipo, id de origem, motivo, data) e a
mensagem é confirmada pelo grupo, sem retry. Assim um evento que nunca vai
passar não fica falhando a cada reentrega. A recusa é idempotente pela chave
`(event_type, source_id)`.

Falhas técnicas do consumidor têm quatro tentativas totais (uma inicial e três
retries não bloqueantes); depois, a mensagem vai para
`invoice-closed.v1.payment.DLT`. Não há redrive automático da DLT. A publicação
no registry confirma apenas que o broker aceitou a mensagem; não rastreia este
grupo.

## Persistência

- `V9__create_payable_invoice_table.sql` (fase 3): uma linha por fatura, chave
  primária `invoice_id`.
- `V11__add_invoice_payments.sql` (fase 4):
  - `payable_invoice.amount_paid`, com CHECK `0 ≤ amount_paid ≤ amount_due`;
  - `invoice_payment`: chave primária `id` (o mesmo id da baixa no `account`),
    `UNIQUE (idempotency_key)` que serve ao `ON CONFLICT` e à leitura na
    repetição, FK para `payable_invoice` verificada no commit (`DEFERRABLE
    INITIALLY DEFERRED`, porque a chave é reservada antes de confirmar que a
    fatura existe), CHECKs de valor positivo e moeda;
  - `payment_rejected_event`: chave primária `(event_type, source_id)`.

Nenhuma FK para tabelas de outros módulos.

## Testes

| Teste | Tipo | Prova |
|---|---|---|
| `PayableInvoiceTest` | unitário | invariantes, pagamento parcial e total, acima do saldo, status, propriedade: sequência aleatória de pagamentos nunca passa do devido |
| `PayInvoiceTest` | unitário | pagamento novo, repetição com os mesmos dados, conflito, fatura inexistente, entrada inválida |
| `RegisterPayableInvoiceTest` | unitário | registro, reentrega, versões 0 e 2 e total negativo recusados com registro da recusa |
| `PaymentModuleIT` | módulo | `@ApplicationModuleTest` standalone: caso de uso registra, valida, audita recusas e deduplica |
| `PaymentIT` | integração | parcial seguido de total libera o limite pelo valor pago; mesma chave não baixa duas vezes; conflito; acima do saldo; fatura quitada; inexistente; mais de 2 casas; pagamento e publicação na mesma transação |
| `PaymentConcurrencyIT` | concorrência | mesma chave em pedidos simultâneos baixa uma vez; pagamentos simultâneos nunca passam do saldo; pagamentos durante o fechamento de novo ciclo mantêm os totais; pagamento que espera o fechamento é aplicado depois sem perder efeito |
| `PaymentFlowIT` | integração | jornada do cadastro à fatura a pagar; fechamento repetido não gera segundo registro |
| `InvoiceClosedKafkaIT` | integração | Testcontainers PostgreSQL + Kafka: tópico e chave, consumo idempotente, DLT e progresso após falha |
