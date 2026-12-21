# Observabilidade

Saúde, métricas, traces e logs da aplicação. Tudo aqui é verificado por teste;
o nome do teste aparece junto de cada regra.

Não há SLO, alerta nem dashboard definidos: nenhum foi pedido, e qualquer número
de meta seria inventado. As métricas existem para quem for definir isso depois.

## Endpoints

Na mesma porta da API (8080, publicada só em `127.0.0.1`). Só os health probes
são públicos; `/actuator` e `/actuator/metrics` exigem Bearer JWT, como o resto
da API (ver [api.md](api.md)).

| Caminho | O que responde |
|---|---|
| `/actuator/health` | `UP` ou `DOWN`, sem detalhes de componentes |
| `/actuator/health/liveness` | o processo está vivo |
| `/actuator/health/readiness` | pronto para tráfego, banco incluído; usado no compose e no smoke da CI |
| `/actuator/metrics` | nomes das métricas |
| `/actuator/metrics/{nome}?tag=chave:valor` | medições de uma métrica, filtradas por tag |

Nenhum outro endpoint do actuator é exposto: `env`, `beans`, `heapdump`,
`loggers`, `configprops`, `threaddump`, `mappings`, `info`, `shutdown`,
`prometheus` e `modulith` respondem 404 quando autenticados (`ActuatorExposureIT`,
e o smoke da CI confere parte deles contra o contêiner com token). Sem token,
qualquer rota do actuator além dos health probes responde 401.

## Métricas de negócio

Cada operação da API gera um timer com o nome da operação. As tags têm valores
de um conjunto fechado: nenhum id, valor monetário ou texto livre vira tag
(`ObservabilityPrivacyIT`, `BusinessMetricsIT`).

| Métrica | Tipo e unidade | `outcome` | `reason` |
|---|---|---|---|
| `credit.customer.registrations` | timer, segundos | `registered`, `refused`, `invalid_input`, `error` | `none`, `duplicate` |
| `credit.limit.approvals` | timer, segundos | `approved`, `refused`, `invalid_input`, `error` | `none`, `credit_line_not_found`, `already_approved`, `concurrent_update` |
| `credit.purchases` | timer, segundos | `authorized`, `refused`, `invalid_input`, `error` | `none`, `insufficient_available_limit`, `account_not_found`, `currency_mismatch` |
| `credit.invoice.closings` | timer, segundos | `closed`, `already_closed`, `refused`, `error` | `none`, `cycle_end_in_future`, `cycle_end_not_after_last_closed`, `account_not_found` |
| `credit.payments` | timer, segundos | `applied`, `replayed`, `refused`, `invalid_input`, `error` | `none`, `key_conflict`, `invoice_not_found`, `exceeds_invoice_balance`, `currency_mismatch` |

O timer conta as chamadas (`COUNT`) e mede a duração (`TOTAL_TIME`, `MAX`).
Além de `outcome` e `reason`, ele traz duas tags que o framework põe:
`module.identifier`, o módulo da operação, e `error`, que vale `none`, ou
`OperationFailure` quando houve falha inesperada.

Leitura das respostas:

- `already_closed` é o fechamento repetido do mesmo ciclo, devolvido por
  idempotência;
- `replayed` é o pagamento repetido com a mesma chave e o mesmo corpo;
- `invalid_input` é a entrada recusada antes de qualquer regra de negócio (400).

Corpo ilegível e cabeçalho ausente são recusados pelo framework antes do
controller e aparecem só em `http.server.requests`.

| Métrica | Tipo e unidade | Tags | O que conta |
|---|---|---|---|
| `credit.events.rejected` | contador, `events` | `event_type` (`InvoiceClosed`) | entregas de evento recusadas na entrada do `payment` e gravadas em `payment_rejected_event` |
| `credit.events.publications.pending` | gauge, `publications` | `status`: `published`, `processing`, `failed`, `resubmitted`, `abandoned` | publicações não concluídas no registro de eventos, por status |

`credit.events.rejected` conta **cada entrega**: a reentrega do mesmo evento
inválido conta de novo, embora o registro de auditoria não duplique
(`PaymentModuleIT`).

O gauge faz um `count(*)` em `event_publication` a cada leitura. As
publicações concluídas não entram, porque o volume delas só cresce.

Também existem as métricas padrão do Spring Boot: `http.server.requests`, JVM e
pool de conexões.

## Traces

Micrometer Tracing com OpenTelemetry. Cada requisição gera um trace com:

1. o span HTTP (`http post /purchases`);
2. o span do módulo de entrada, criado pelo Spring Modulith
   (`Purchase > ...PurchaseController.authorize(...)`);
3. o span de negócio (`purchase authorize`), com os ids da operação
   (`customer.id`, `purchase.id`, `invoice.id`, `payment.id`,
   `idempotency_key`), `outcome` e `reason`;
4. os spans de cada módulo chamado (`ReserveLimit.reserve`, `BillCycle.bill`,
   `ApplyPayment.applyPayment`).

Os listeners de evento rodam depois do commit, em outra thread, e continuam no
mesmo trace (`TracingJourneyIT`).

Recusa de negócio não marca o span de negócio como erro; falha inesperada marca
(`BusinessOperationTest`).

### Exportação

| Variável | Padrão | Efeito |
|---|---|---|
| `OTEL_EXPORTER_OTLP_TRACES_ENDPOINT` (ou `OTEL_EXPORTER_OTLP_ENDPOINT`) | ausente | sem ela nenhum trace sai do processo; com ela, exportação OTLP/HTTP para o endereço dado (`OtlpExportOptInIT`) |
| `TRACING_SAMPLING_PROBABILITY` | `1.0` | fração de traces amostrados |
| `OTLP_METRICS_EXPORT_ENABLED` | `false` | exportação de métricas por OTLP; a leitura padrão é por `/actuator/metrics` |

> **Amostragem de 100% é o padrão para uso local.** Com tráfego real, o custo
> de gerar e exportar todos os traces pediria uma fração menor. Este
> repositório não fixa qual: não há volume nem meta que justifique um número.

O compose não sobe coletor nem visualizador de traces. Para ver os traces,
aponte `OTEL_EXPORTER_OTLP_TRACES_ENDPOINT` para um coletor seu.

## Logs

Em execução normal, o console sai em JSON no formato ECS, com `traceId` e
`spanId` em cada linha emitida dentro de uma requisição ou de um listener; o
perfil de teste usa texto.

| Situação | Nível | Pilha |
|---|---|---|
| Recusa de negócio ou entrada inválida: `Operação 'purchase authorize' recusada: outcome=refused, reason=insufficient_available_limit` | INFO | não |
| Evento recusado na entrada de um módulo: `Evento InvoiceClosed recusado e registrado para auditoria: invoiceId=..., version=...` | WARN | não |
| Falha inesperada que vira 500: `Erro inesperado ao atender requisição HTTP` | ERROR | sim, sem mensagens |

Esses níveis são cobertos por `ObservabilityPrivacyIT`, `BusinessOperationTest`
e `PaymentModuleIT`.

Na falha inesperada, o log leva o tipo e a pilha de cada causa, mas não a
mensagem. Mensagem de exceção inesperada não tem formato garantido e pode
trazer SQL com valores ou dado do cliente (`ApiErrorHandlerTest`). O trace id
na linha leva ao trace da requisição.

## Privacidade

Nenhum span, métrica ou log carrega:

- nome, e-mail ou documento do cliente;
- valor monetário;
- mensagem de exceção.

`ObservabilityPrivacyIT` prova isso por varredura. Ele roda uma jornada com dados
e valores distintivos, incluindo recusas, entrada inválida, pagamento duplicado e
um erro 500 provocado. Depois procura esses dados, com e sem ponto decimal, em
três lugares:

- nos nomes, atributos, eventos e status de todos os spans;
- em todas as tags de todas as métricas;
- no log capturado.

O que garante isso:

- **Ids nos spans:** os spans de negócio só aceitam id do tipo `UUID`.
- **Métricas:** recebem só `outcome` e `reason`, de enums e constantes.
- **Exportação de spans:** passa por um saneador (`SanitizingSpanExporter`) que
  remove `exception.message`, `exception.stacktrace` e a descrição do status de
  todo span, de qualquer origem. Sem ele, o span de módulo do Spring Modulith
  exportava a pilha da violação de unicidade do cadastro, e o detalhe do
  PostgreSQL nessa pilha traz o e-mail do cliente. O teste de varredura pegou
  esse vazamento. Fica o tipo da exceção (`exception.type`).

## Limitações

- O span de módulo do Spring Modulith marca como erro qualquer exceção que
  atravessa o módulo, inclusive uma recusa de negócio. O span de negócio, que é
  o que descreve o resultado, não marca. Quem filtrar traces por erro deve olhar
  o atributo `outcome` do span de negócio.
- O Spring Modulith guarda o interceptor de observação de cada módulo num cache
  estático por identificador do módulo. Com vários contextos Spring na mesma
  JVM, o que só acontece nos testes, um módulo fica preso ao registry do primeiro
  contexto. Por isso `TracingJourneyIT` roda numa JVM própria (execução
  `isolated-tracing-it` do failsafe). Em produção há um contexto só.
- A autorização do actuator é a mesma da API: exige JWT válido, mas não há papéis
  ou escopos separados para operador de métricas.
