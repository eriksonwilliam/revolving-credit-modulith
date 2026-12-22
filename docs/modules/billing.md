# Módulo `billing`

## Responsabilidade

Fechamento da fatura de um ciclo: soma as compras feitas antes do corte, pede
ao `account` que transforme essas reservas em saldo devedor, grava a fatura e
publica `InvoiceClosed` pelo registro transacional de eventos. Depois do commit,
somente esse evento é mapeado para o contrato Kafka v1.

> **Limitações explícitas da v1:**
> - **Sem juros de rotativo**, multa, tarifa ou qualquer encargo. O total
>   da fatura é só a soma das compras. Nenhuma taxa ou regra de cobrança foi
>   inventada.
> - **Sem calendário de ciclo.** O ciclo é identificado por (cliente, corte), e
>   o corte é informado por quem chama `CloseInvoice`. Não existe dia de
>   fechamento, agendamento automático nem vencimento.
> - **Sem pagamento mínimo nem vencimento**: o `payment` só registra a fatura a
>   pagar (ver [payment](payment.md)).
> - **API HTTP desde a fase 4**: `POST /invoices`, autenticada por Bearer JWT e
>   autorizada pelo dono da conta (ver [API](../api.md)).

## Estrutura de pacotes

```
billing/
├── package-info.java             allowedDependencies = {"account", "shared"}
├── InvoiceClosed.java            API: evento público, externalizado para Kafka
├── InvoiceClosedV1Payload.java   API: contrato JSON de transporte v1
├── domain/                       Invoice, InvoiceId, InvoiceLine, InvalidInvoiceDataException, sem Spring
├── application/                  CloseInvoice, InvoiceRepository, InvoiceIdGenerator, InvoiceClosingRefusedException
└── infrastructure/               JdbcInvoiceRepository, externalização Kafka, configuração
```

O `billing` conhece só a API raiz do `account` (`AccountBilling`,
`BilledCycle`, `BilledReservation` e as exceções), verificado pela regra
ArchUnit `billingSoConheceAApiRaizDoAccount`. Não conhece o `purchase`
(`billingNaoConheceOPurchase`): a compra chega ao `billing` como a reserva que
ela fez no `account`, com o mesmo identificador.

## Fluxo

```mermaid
sequenceDiagram
    participant C as chamador
    participant B as CloseInvoice
    participant DB as invoice
    participant A as account (AccountBilling)
    participant R as Event Publication Registry
    participant K as Kafka invoice-closed.v1
    C->>B: execute(customerId, cycleEnd)
    B->>B: corte no futuro? recusa
    B->>DB: INSERT cabeçalho ON CONFLICT (customer_id, cycle_end) DO NOTHING
    alt ciclo já tem fatura
        B-->>C: fatura existente (sem faturar, sem evento)
    else ciclo reservado
        B->>A: bill(customerId, cycleEnd) na mesma transação
        A-->>B: reservas abertas antes do corte e total
        B->>DB: total, quantidade e uma linha por compra
        B->>R: InvoiceClosed (mesma transação)
        B-->>C: fatura fechada
    end
    Note over R,K: Após o commit, o Modulith externaliza somente InvoiceClosed
    R->>K: InvoiceClosedV1Payload, chave invoiceId
```

## Regras do fechamento

| Situação | Resultado | Teste |
|---|---|---|
| Compras antes do corte | entram na fatura; total = soma; reservado → saldo; disponível igual | `somaAsComprasDoCicloETransformaReservaEmSaldoSemMudarODisponivel` |
| Compra no corte ou depois | fica para o ciclo seguinte (corte exclusivo) | mesmo teste, `cicloSeguinteCobraSoAsComprasNovas` |
| Nenhuma compra no ciclo | fatura `0.00`, sem linhas, `InvoiceClosed` publicado | `faturaVaziaFechaComZeroEPublicaOEvento` |
| Mesmo ciclo fechado de novo | devolve a fatura existente; nada é faturado nem publicado de novo | `fechamentoRepetidoDoMesmoCicloDevolveAMesmaFaturaSemNovoEventoNemNovoSaldo` |
| Corte no futuro | `InvoiceClosingRefusedException(CYCLE_END_IN_FUTURE)`, nenhum efeito | `corteNoFuturoEhRecusadoSemNenhumEfeito` |
| Corte não posterior ao último fechado | `InvoiceClosingRefusedException(CYCLE_END_NOT_AFTER_LAST_CLOSED)`, nenhum efeito | `corteNaoPosteriorAoUltimoFechadoEhRecusadoSemNenhumEfeito` |
| Cliente sem conta | `InvoiceClosingRefusedException(ACCOUNT_NOT_FOUND)`, nenhum efeito | `clienteSemContaEhRecusadoSemGravarFatura` |

"Nenhum efeito" é verificado no banco: sem fatura, sem linha, reservado e saldo
iguais, nenhuma reserva marcada, nenhum corte registrado na conta e nenhuma
publicação.

## Evento `InvoiceClosed` e contrato Kafka

```java
record InvoiceClosed(UUID invoiceId, UUID customerId, Instant cycleEnd, Money total,
                     int purchaseCount, Instant occurredAt, int version)
```

- Publicado uma vez por fatura, na transação do fechamento. Rollback apaga
  fatura, faturamento na conta e publicação do registry juntos
  (`faturaEPublicacaoSaoGravadasNaMesmaTransacao`). O Kafka só recebe depois do
  commit (`rollbackDoFechamentoNaoPublicaNoKafka`).
- O evento é mapeado para `InvoiceClosedV1Payload`; tópico
  `invoice-closed.v1`, chave estável `invoiceId`. O JSON inclui
  `invoiceId`, `customerId`, `cycleEnd`, `total.amount`, `total.currency`,
  `purchaseCount`, `occurredAt` e `version`, sem nome, e-mail ou documento.
- `payment` e `notification` leem em grupos independentes. O registro do
  Modulith fica `COMPLETED` quando o broker aceita a mensagem; não acompanha o
  consumo pelos grupos.
- Falha do produtor pode ser reprocessada no reinício configurado ou por
  reenvio explícito. No Modulith 2.2, a política nativa abandona após cinco
  tentativas do externalizador, sem retry periódico em execução.
- Kafka no Compose é de nó único, porta em `127.0.0.1`; não representa
  administração nem alta disponibilidade de cluster em produção.
- Não carrega nome, e-mail, documento nem itens da fatura
  (`eventoNaoCarregaDadosPessoais`).
- `version = 1`. Mudança incompatível vira versão nova; consumidores recusam
  versões que não conhecem.

## Concorrência

**Ordem dos locks, sempre a mesma:** primeiro a chave (cliente, corte) da
fatura, pelo `INSERT ... ON CONFLICT`, depois a linha da conta, pelo
`SELECT ... FOR UPDATE` do `account`. A compra só toma o lock da conta. Não há
ciclo de espera possível entre fechamentos e compras.

- Dois fechamentos do mesmo ciclo: o segundo `INSERT` espera o primeiro
  terminar. Se ele confirmou, o conflito devolve zero linhas e a fatura
  existente é lida. Se desfez, o segundo fecha normalmente.
- Fechamento e compra na mesma conta: a compra espera o lock da conta. Ao obtê-lo
  recebe um instante posterior ao corte, que já estava no passado quando o
  fechamento começou, então cai no ciclo seguinte.

Provas em `InvoiceClosingConcurrencyIT`, com threads reais liberadas juntas:

| Teste | Prova |
|---|---|
| `fechamentosSimultaneosDoMesmoCicloGeramUmaFaturaEUmEvento` (5 repetições) | 4 fechamentos do mesmo ciclo devolvem a mesma fatura; uma linha em `invoice`, um evento, saldo somado uma vez |
| `comprasDuranteFechamentosSaoCobradasNoMaximoUmaVezEOsTotaisFecham` (5 repetições) | 12 compras e 4 fechamentos de cortes diferentes disputando a conta: nenhuma compra em duas faturas, nenhuma linha com compra no corte ou depois, soma das faturas = saldo = soma das compras, reservado zero ao final |
| `compraQueEsperaOFechamentoFicaParaOCicloSeguinte` | determinístico: o fechamento segura o lock, a compra espera (visto em `pg_stat_activity`), recebe instante posterior ao corte e entra só na fatura seguinte |
| `fechamentoNaoBloqueiaOutraConta` | uma compra em outra conta passa enquanto o fechamento segura o lock |

**Sabotagens feitas para validar os testes** (código restaurado depois):

1. Sem o `FOR UPDATE` em `JdbcAccountRepository.lockByCustomerId`, a
   propriedade falhou nas 5 repetições (compra cobrada duas vezes, faturamento
   maior que o reservado) e o teste determinístico falhou por atualização
   perdida do saldo.
2. Com o `ON CONFLICT` do cabeçalho trocado por "consulta e depois insere",
   `fechamentosSimultaneosDoMesmoCiclo...` falhou nas 5 repetições com
   `DuplicateKeyException`.

## Persistência — migration V8

`db/migration/billing/V8__create_invoice_tables.sql`:

- `invoice`: `UNIQUE (customer_id, cycle_end)`, que serve ao `ON CONFLICT`
  que serializa fechamentos do mesmo ciclo e à leitura da fatura existente.
  `currency`, `total` e `purchase_count` são preenchidos na mesma transação
  que insere a linha, porque o cabeçalho é gravado antes de faturar a conta.
  Uma CHECK exige os três juntos, e nenhuma transação confirmada os deixa
  nulos (verificado ao final da propriedade concorrente). CHECKs: total ≥ 0,
  quantidade ≥ 0, `closed_at >= cycle_end`.
- `invoice_line`: PK `(invoice_id, purchase_id)`, que serve à leitura das
  compras da fatura, e `UNIQUE (purchase_id)`, para que uma compra nunca entre
  em duas faturas mesmo se a aplicação errar. FK para `invoice` **dentro do
  módulo**.
- Nenhuma FK para tabelas de outros módulos (`DatabaseBootstrapIT`, ADR-003).

## Testes

| Teste | Tipo | Prova |
|---|---|---|
| `InvoiceTest` | unitário | soma, fatura vazia, evento registrado uma vez, restauração sem evento, corte exclusivo, compra repetida, moeda, corte no futuro, campos obrigatórios |
| `InvoiceClosedTest` | unitário | versão atual e campos obrigatórios do evento |
| `InvoiceClosedKafkaIT` | integração | PostgreSQL e Kafka reais via Testcontainers: contrato, chave, consumo em ambos os grupos, duplicata, DLT, rollback e seletividade |
| `CloseInvoiceTest` | unitário | fechamento, repetição sem novo faturamento nem evento, corte no futuro sem efeito, tradução das recusas do `account` |
| `InvoiceClosingIT` | integração | regras da tabela acima contra PostgreSQL real, registro transacional e reenvio |
| `InvoiceClosingConcurrencyIT` | integração | concorrência (tabela acima) |
