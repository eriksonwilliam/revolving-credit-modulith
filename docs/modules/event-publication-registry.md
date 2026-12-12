# Event Publication Registry

Os módulos se comunicam por eventos de aplicação do Spring. O
**Event Publication Registry** do Spring Modulith 2.2.0
(`spring-modulith-starter-jdbc`) grava cada publicação no PostgreSQL, na mesma
transação da operação de negócio, para que um evento não se perca se o
consumidor falhar ou a aplicação cair.

Nenhum mecanismo próprio foi criado: não há tabela, barramento ou agendador
escrito neste projeto. Tudo abaixo é comportamento da biblioteca, verificado no
código-fonte da versão 2.2.0 e nos testes de integração.

## Como funciona

1. `CreateCustomer` grava o cliente e chama `ApplicationEventPublisher.publishEvent(CustomerRegistered)`
   (o mesmo vale para `ApproveCreditLimit` com `CreditLimitApproved` e
   `CloseInvoice` com `InvoiceClosed`, `PayInvoice` com `PaymentApplied`).
2. Para **cada listener transacional** do evento (`@ApplicationModuleListener`
   ou `@TransactionalEventListener`), o Modulith insere uma linha em
   `event_publication` **dentro da transação corrente**.
3. Se a transação faz rollback, cliente e publicações desaparecem juntos.
4. Depois do commit, o listener é chamado de forma assíncrona, na sua própria
   transação. Se termina sem erro, a publicação fica `COMPLETED` com
   `completion_date`; se lança exceção, fica `FAILED`.

**Importante:** sem nenhum listener transacional, publicar o evento **não grava
nada** no registro — não há para quem entregar.

| Evento | Consumidores de produção | Consumidores de teste |
|---|---|---|
| `CustomerRegistered` | `creditline.infrastructure.CustomerRegisteredListener` (abre a linha `PENDING`, idempotente) | `ConsumerProbe`, `RestartProbe` |
| `CreditLimitApproved` | `account.infrastructure.CreditLimitApprovedListener` (abre a conta, idempotente); `notification.infrastructure.NotificationListener` (registra a notificação, idempotente) | `ApprovedLimitProbe` |
| `InvoiceClosed` | `payment.infrastructure.InvoiceClosedListener` (registra a fatura a pagar, idempotente pelo id da fatura); `notification.infrastructure.NotificationListener` | `InvoiceClosedProbe` |
| `PaymentApplied` | `notification.infrastructure.NotificationListener` | `PaymentAppliedProbe` |

O padrão comum aos módulos está no
[ADR-002](../adr/ADR-002-eventos-com-registro-transacional.md).

Cada consumidor gera a sua própria linha em `event_publication`
(`listener_id`), concluída ou com falha de forma independente.

## Estrutura e Flyway

- A tabela `event_publication` é criada pela migration
  `db/migration/modulith/V3__create_event_publication_registry.sql`, com o DDL
  oficial **V2** copiado sem alteração do artefato
  `spring-modulith-events-jdbc:2.2.0` (`schemas/v2/schema-postgresql.sql`). V2 é
  a estrutura padrão da linha 2.x (`use-legacy-structure=false`).
- `spring.modulith.events.jdbc.schema-initialization.enabled=false` (o padrão da
  biblioteca, explicitado no `application.yml`): o Flyway é a única fonte de
  evolução do schema.
- A tabela `event_publication_archive` não é criada: só é usada com
  `completion-mode=archive`, e usamos o padrão `update`.
- Ao atualizar o Spring Modulith, comparar o DDL oficial da nova versão; se
  mudar, criar uma migration nova. A compatibilidade atual é comprovada pelos
  testes de integração, que gravam, atualizam e reenviam publicações nessa
  tabela.

## Situações e o que é garantido

| Situação | Comportamento | Garantido por | Teste |
|---|---|---|---|
| Falha ao persistir o cliente (duplicidade) | exceção antes de publicar; nada gravado | ordem no caso de uso + transação | `falhaAoPersistirNaoRegistraPublicacao` |
| Falha durante a publicação (listener síncrono lança) | rollback do cliente e da publicação | transação do caso de uso | `falhaDuranteAPublicacaoDesfazOCadastro` |
| Falha na transação depois de publicar | publicação existia antes do commit; rollback apaga ambos | Modulith grava na transação corrente | `publicacaoEhGravadaNaMesmaTransacaoDoCliente` |
| Consumidor falha | cliente continua gravado; publicação `FAILED`, sem `completion_date` | Modulith | `falhaDoConsumidorMantemOClienteEDeixaAPublicacaoParaReenvio` |
| Reenvio manual | `FailedEventPublications.resubmit(...)` chama o listener de novo; vira `COMPLETED` | Modulith | mesmo teste acima |
| Reinicialização com publicação pendente | com `republish-outstanding-events-on-restart=true`, reenviada ao subir; com `false`, continua `FAILED` | Modulith | `CustomerEventRecoveryIT` |
| Consumidor concluiu | `COMPLETED` com `completion_date`; a linha permanece (modo `update`) | Modulith | `criacaoRegistraPublicacaoQueEhConcluidaPeloConsumidor` |
| `CustomerRegistered` entregue mais de uma vez | uma única linha de crédito | `ON CONFLICT (customer_id) DO NOTHING` no `creditline` | `eventoEntregueMaisDeUmaVezAbreUmaUnicaLinha`, `customerRegisteredRepetidoNaoDuplicaALinha` |
| Falha na transação da aprovação | nem aprovação nem publicação de `CreditLimitApproved` | transação do caso de uso | `aprovacaoEPublicacaoSaoGravadasNaMesmaTransacao` |
| Aprovações simultâneas da mesma linha | uma aprovação, um evento; as outras falham e desfazem a própria publicação | versão otimista em `credit_line` | `aprovacoesSimultaneasGeramUmaUnicaAprovacaoEUmUnicoEvento` |
| `CreditLimitApproved` entregue mais de uma vez | uma única conta | `ON CONFLICT DO NOTHING` (linha de crédito e cliente) no `account` | `creditLimitApprovedReentregueNaoAbreSegundaConta`, `reentregaDaAprovacaoNaoAbreSegundaConta` |
| Reenvio de `CreditLimitApproved` | evento desserializado do JSON com `Money` igual ao original | Modulith + Jackson | `falhaDoConsumidorMantemAAprovacaoEPermiteReenvio` |
| Falha na transação do fechamento | nem fatura, nem faturamento na conta, nem publicação de `InvoiceClosed` | transação do caso de uso | `faturaEPublicacaoSaoGravadasNaMesmaTransacao` |
| Fechamentos simultâneos do mesmo ciclo | uma fatura, um evento; os outros devolvem a fatura existente | `ON CONFLICT (customer_id, cycle_end)` em `invoice` | `fechamentosSimultaneosDoMesmoCicloGeramUmaFaturaEUmEvento` |
| Fechamento repetido do mesmo ciclo | nenhuma publicação nova | idem | `fechamentoRepetidoDoMesmoCicloDevolveAMesmaFaturaSemNovoEventoNemNovoSaldo` |
| Reenvio de `InvoiceClosed` | evento desserializado igual ao original | Modulith + Jackson | `falhaDoConsumidorMantemAFaturaEPermiteReenvio` |
| `InvoiceClosed` entregue mais de uma vez | um único registro no `payment`, valor inalterado | `ON CONFLICT (invoice_id) DO NOTHING` | `reentregaDoMesmoEventoNaoDuplicaNemAlteraOValor`, `fechamentoRepetidoNaoRegistraSegundaFaturaAPagar` |
| `InvoiceClosed` inválido (versão desconhecida, total negativo) | fatura não gravada; recusa gravada em `payment_rejected_event`; publicação `COMPLETED` | validação no caso de uso do `payment` | `versaoDesconhecidaNaoGravaAFaturaRegistraARecusaEConcluiAPublicacao`, `totalNegativoNaoGravaAFaturaRegistraARecusaEConcluiAPublicacao` |
| `InvoiceClosed` inválido entregue de novo | uma única recusa | `ON CONFLICT (event_type, source_id) DO NOTHING` | `reentregaDeEventoInvalidoNaoDuplicaARecusa` |
| Falha na transação do pagamento | nem pagamento, nem baixa na conta, nem publicação de `PaymentApplied` | transação do caso de uso | `pagamentoEPublicacaoSaoGravadosNaMesmaTransacao` |
| Evento entregue mais de uma vez ao `notification` | uma única notificação, inalterada | `ON CONFLICT (kind, source_id) DO NOTHING` | `reentregaDoMesmoEventoNaoDuplicaNemAltera` |
| Mesma chave de pagamento repetida | um pagamento, um evento | `ON CONFLICT (idempotency_key) DO NOTHING` | `mesmaChaveComMesmosDadosNaoBaixaDuasVezes`, `mesmaChaveEmPedidosSimultaneosBaixaUmaVezSo` |

### O que **não** é garantido e depende de decisões futuras

- **Entrega exatamente uma vez: não existe.** A entrega é *pelo menos uma vez*:
  um consumidor pode concluir o trabalho e a aplicação cair antes de marcar a
  publicação, e ela será reenviada. **Todo consumidor deve ser idempotente.**
- **Nova tentativa automática durante a execução: não existe por padrão.** Uma
  publicação `FAILED` só é reenviada ao reiniciar (com a propriedade ligada) ou
  quando algo chama `FailedEventPublications.resubmit(...)` /
  `IncompleteEventPublications`. A política de retry (intervalo, limite,
  abandono via `applyAbandonPolicy`) deve ser decidida junto com o primeiro
  consumidor real, não antes.
- **Várias instâncias:** com `republish-outstanding-events-on-restart=true`,
  uma instância que sobe reenvia publicações ainda em processamento em outra.
  Hoje há uma instância só; ao escalar horizontalmente, rever esta propriedade.
- **Crescimento da tabela:** no modo `update` as publicações concluídas ficam.
  Será preciso limpar com `CompletedEventPublications.deletePublicationsOlderThan`
  ou trocar o modo para `delete`/`archive`.
- **Evento inválido não fica falhando.** O `payment` recusa `InvoiceClosed` de
  versão desconhecida ou com total negativo, grava a recusa em
  `payment_rejected_event` e conclui a publicação. Só um evento que nem
  desserializa (moeda fora da ISO 4217) fica `FAILED`.
- **Falha transitória sem retry automático.** Uma publicação `FAILED` por banco
  fora, por exemplo, espera reinicialização ou reenvio manual. Política de
  retry: issue #12.
- **Publicações paradas:** a 2.2.0 tem detecção de publicações paradas
  (`spring.modulith.events.staleness.*`), não configurada ainda.

## Configuração

```yaml
spring:
  modulith:
    events:
      jdbc:
        schema-initialization:
          enabled: false
      republish-outstanding-events-on-restart: ${EVENTS_REPUBLISH_ON_RESTART:true}
```

## Como validar

Automaticamente:

```bash
# só os testes de integração do registro; o gate de cobertura é desligado porque
# a execução parcial não cobre o projeto inteiro
mvn verify -Dit.test='CustomerEvent*IT,CreditLineEventFlowIT,InvoiceClosingIT,PaymentModuleIT,PaymentIT' -Djacoco.skip=true
```

Manualmente, com o Docker Compose:

```bash
docker compose up -d --build --wait
docker compose exec postgres sh -c \
  'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "\d event_publication"'
docker compose exec postgres sh -c \
  'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "select version, description from flyway_schema_history"'
```

Cada cliente cadastrado gera uma publicação de `CustomerRegistered` para o
`creditline`. Ainda não há API HTTP para criar clientes; a criação é exercitada
pelos testes de integração.

Consulta útil quando houver consumidores:

```sql
select status, count(*) from event_publication group by status;
```
