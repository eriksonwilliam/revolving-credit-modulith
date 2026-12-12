# Módulo `notification`

## Responsabilidade

Reage aos eventos públicos dos outros módulos e grava **um registro auditável
por notificação**, idempotente por tipo e id de origem. Não tem regra de
negócio e não consulta nenhum outro módulo: usa só o que vem no evento.

| Evento | Origem | Tipo gravado | `source_id` |
|---|---|---|---|
| `CreditLimitApproved` | `creditline` | `CREDIT_LIMIT_APPROVED` | id da linha de crédito |
| `InvoiceClosed` | `billing` | `INVOICE_CLOSED` | id da fatura |
| `PaymentApplied` | `payment` | `PAYMENT_APPLIED` | id do pagamento |

> **Limitações explícitas:** não há envio real de e-mail, SMS ou push, nem
> texto de mensagem, preferência de canal ou consentimento. O registro guarda
> só identificadores e instantes, sem dados pessoais. A versão do evento é
> registrada para auditoria, mas não é interpretada: a notificação usa apenas
> campos que as versões futuras mantêm, porque a evolução dos contratos é
> aditiva.

## Estrutura de pacotes

```
notification/
├── package-info.java     allowedDependencies = {"creditline", "billing", "payment", "shared"}
├── domain/               Notification, NotificationKind, sem Spring
├── application/          RecordNotification (+Command), NotificationRepository
└── infrastructure/       NotificationListener, JdbcNotificationRepository, configuração
```

Não publica API. Só `infrastructure.NotificationListener` conhece os outros
módulos, e só pelos eventos do pacote raiz
(`soOAdapterDeEntradaDoNotificationConheceOutrosModulos`). `shared` está na
lista por exigência do Spring Modulith, mas o módulo não usa nenhum tipo dele.

## Fluxo

Cada método de `NotificationListener` é um consumidor próprio no Event
Publication Registry: roda depois do commit da origem, de forma assíncrona e na
sua própria transação, e não interfere nos outros consumidores do mesmo evento.

```
evento → NotificationListener → RecordNotification
       → INSERT ... ON CONFLICT (kind, source_id) DO NOTHING
```

A reentrega do mesmo evento não duplica nem altera o registro. Falha transitória
deixa a publicação `FAILED`, sem nova tentativa automática (issue #12).

**Sabotagem feita para validar o teste:** com
`ON CONFLICT ... DO UPDATE SET recorded_at = excluded.recorded_at`,
`reentregaDoMesmoEventoNaoDuplicaNemAltera` falhou porque o `recorded_at` mudou.
Código restaurado.

## Persistência — migration V12

`db/migration/notification/V12__create_notification_table.sql`: chave primária
`(kind, source_id)`, que é a chave de idempotência; CHECK dos três tipos.
Nenhum outro índice, porque nenhuma outra consulta existe. Nenhuma FK, porque
as tabelas de origem são de outros módulos.

## Testes

| Teste | Tipo | Prova |
|---|---|---|
| `NotificationTest` | unitário | campos obrigatórios |
| `RecordNotificationTest` | unitário | registro com o instante do relógio, reentrega sem duplicar nem alterar, mesma origem em tipos diferentes |
| `NotificationModuleIT` | módulo | `@ApplicationModuleTest` standalone, sem beans de outros módulos: os três eventos geram notificação; reentrega não duplica nem altera |
| `NotificationFlowIT` | integração | jornada real: aprovação, fechamento e pagamento geram uma notificação cada |
