# ADR-005 — `billing` como primeiro candidato a serviço

- **Status:** aceito. A decisão é **não extrair agora**, e sim fixar qual
  módulo sairia primeiro, o que precisaria mudar e quais sinais justificariam
  a extração.
- **Data:** 2026-12-12
- **Fase:** 6 (fechamento da v1.0)
- **Relacionado:** [ADR-001](ADR-001-monolito-modular.md),
  [ADR-002](ADR-002-eventos-com-registro-transacional.md),
  [ADR-003](ADR-003-banco-unico-com-fronteira-por-modulo.md),
  [módulo billing](../modules/billing.md),
  [observabilidade](../observability.md)

## Contexto

O ADR-001 escolheu o monólito modular porque não havia motivo explícito para
microsserviço: time separado, escala independente ou ciclo de deploy distinto.
Isso continua verdade na v1.0. Nenhum desses motivos existe hoje, e este
repositório não tem tráfego, time nem custo real que sirva de medida.

Uma das razões para modularizar é deixar a extração possível sem reescrita.
Vale registrar, enquanto o desenho está fresco, qual módulo seria o primeiro e
quanto custaria tirá-lo, para que a decisão futura parta de fatos do código e
não de intuição.

## Decisão

1. **O `billing` não é extraído na v1.0.** Continua um módulo da mesma
   aplicação, no mesmo banco.
2. **Se algum módulo for extraído, o primeiro candidato é o `billing`.**
3. **A extração só começa diante de um dos sinais listados abaixo**, registrado
   num ADR novo que substitui este.

## Por que o `billing`

| Critério | Situação do `billing` na v1.0 |
|---|---|
| Dados próprios e isolados | é dono só de `invoice` e `invoice_line` (`db/migration/billing/V8`); nenhuma FK cruza para outro módulo (ADR-003, verificado por `DatabaseBootstrapIT`) |
| Quem depende dele | só pelo evento `InvoiceClosed`. O `payment` mantém a própria cópia (`payable_invoice`) e não lê tabelas do `billing`; o `notification` grava um registro por fato |
| Consumidores já idempotentes | `payment` grava com `on conflict (invoice_id) do nothing`, e evento inválido vai para `payment_rejected_event` sem duplicar; `notification` usa `on conflict (kind, source_id) do nothing` |
| Contrato já versionado | `InvoiceClosed` carrega `version` (`CURRENT_VERSION = 1`), e o `payment` recusa versão desconhecida |
| Onde a mudança de negócio deve acontecer | é o módulo das limitações mais visíveis da v1: sem juros, encargos, calendário de fechamento nem vencimento. Regras de cobrança tendem a mudar num ritmo diferente de autorização de compra |
| Dependências de saída | uma chamada síncrona: `AccountBilling.bill`, no `account` |

O `notification` seria mais fácil de extrair, porque só consome eventos. Mas
não há razão de negócio para que ele tenha deploy ou escala próprios. Extrair
o mais fácil, e não o que tem motivo, seria arquitetura por conveniência.

## O que precisaria mudar

### Fronteira de dados

- `invoice` e `invoice_line` iriam para um banco do novo serviço. A migration
  V8 já está numa pasta só do `billing`, e não há FK a desfazer.
- **O ponto difícil é a atomicidade com o `account`.** Hoje o fechamento chama
  `AccountBilling.bill` dentro da mesma transação (`Propagation.MANDATORY`):
  as reservas viram saldo devedor, a fatura é gravada e `InvoiceClosed` vai
  para o registro transacional do Modulith, tudo ou nada. O Kafka recebe o
  contrato externo somente depois do commit. Em dois processos, a atomicidade
  entre `account` e `billing` deixa de existir. Seria preciso escolher, num ADR
  próprio, entre:
  - o `account` faturar as reservas por comando idempotente, identificado por
    (cliente, corte), e publicar o resultado; o `billing` montaria a fatura a
    partir desse resultado;
  - o `billing` chamar o `account` por API síncrona com chave de idempotência
    (cliente, corte), e tratar o caso de o `account` ter faturado e o
    `billing` ter falhado antes de gravar.
- Em qualquer das opções, a consistência entre fatura e saldo passa a ser
  eventual e precisa de teste de falha parcial.

### `InvoiceClosed` como evento de integração

- A issue #8 já externaliza `InvoiceClosed` para o Kafka local/CI: contrato
  JSON v1 explícito, tópico `invoice-closed.v1`, chave `invoiceId`, grupos
  separados para `payment` e `notification`. Os consumidores são idempotentes e
  a entrega é pelo menos uma vez.
- A externalização continua dentro do monólito modular. O registro do Modulith
  grava a publicação na transação do fechamento; o envio ao broker ocorre
  depois do commit. Isso não cria um serviço separado nem afirma administração
  ou alta disponibilidade de cluster em produção.
- Uma extração real ainda exigiria decidir propriedade do outbox e do broker,
  compatibilidade/gestão do contrato entre deploys, observabilidade
  distribuída, redrive operacional da DLT e consistência entre os dois serviços.

### Idempotência

- Os consumidores já descartam repetição pelo id da fatura. Fora do processo,
  a entrega passa a ser no mínimo uma vez e pode chegar fora de ordem. Isso
  exige manter essa garantia e definir o que fazer com evento antigo que chega
  depois de um mais novo.
- O fechamento já é idempotente por (cliente, corte). A chamada ao `account`
  também precisaria ser.

### Observabilidade

- O trace atravessa o fechamento, o `BillCycle` e os listeners Kafka no mesmo
  processo, com observação Kafka habilitada (`TracingJourneyIT`). Com dois
  serviços, seria necessário validar a propagação de contexto entre processos
  e coletores independentes.
- As métricas `credit.invoice.closings` e `credit.events.rejected` continuam
  válidas. Passam a ser necessárias também a fila de mensagens não entregues e
  o atraso entre fechamento e consumo, porque deixa de haver commit único.
- A regra de privacidade continua: nenhum dado pessoal, valor monetário ou
  mensagem de exceção em span, métrica ou log. O saneamento de exportação
  (`SanitizingSpanExporter`) teria de existir nos dois serviços.

## Sinais que justificariam extrair

Qualquer um destes, observado e registrado, não presumido:

- **Time separado.** Um time passa a ser dono de cobrança e precisa entregar
  sem coordenar deploy com quem cuida de compra e limite.
- **Ciclo de deploy distinto.** Mudanças de cobrança (encargos, calendário,
  regras regulatórias) passam a sair num ritmo que o deploy conjunto atrasa
  ou arrisca.
- **Escala ou perfil de carga diferente.** O fechamento em lote de muitos
  ciclos passa a disputar banco e CPU com a autorização de compra, medido, e
  isso não se resolve no próprio monólito (índice, lote, réplica de leitura).
- **Isolamento de falha.** Uma falha no fechamento derruba ou degrada a
  autorização de compra, e o isolamento dentro do processo não basta.

Sem um desses sinais, a extração só acrescentaria rede, consistência eventual,
broker e operação, sem benefício. É o mesmo argumento do ADR-001.

Este ADR não estima volume, latência, custo nem tamanho de time: não há dado
real para isso, e qualquer número seria inventado.

## Consequências

### Positivas

- Quem decidir extrair parte de uma lista concreta do que muda, com o ponto
  difícil (atomicidade com o `account`) nomeado de antemão.
- Mudanças até lá podem evitar aumentar o acoplamento do `billing`: nenhuma
  chamada síncrona nova para outro módulo sem registrar o motivo.

### Negativas

- A lista envelhece com o código. Se o `billing` ganhar novas dependências,
  este ADR precisa ser revisto.
- Escolher um candidato agora pode ancorar a decisão futura. Os sinais acima
  valem para qualquer módulo, e o candidato pode mudar.

## Alternativas descartadas

| Alternativa | Motivo |
|---|---|
| Extrair o `billing` na v1.0 | nenhum dos sinais existe; traria rede, broker e consistência eventual sem motivo (ADR-001) |
| Não registrar candidato nenhum | a extração possível foi uma das razões do desenho modular; sem registro, o custo real (atomicidade com o `account`) só seria descoberto na hora |
| `notification` como primeiro candidato | mais simples de mover, mas sem motivo de negócio para deploy ou escala próprios |
| `account` como primeiro candidato | é o centro das chamadas síncronas (`purchase`, `billing`, `payment`); tirá-lo quebraria três transações de uma vez |
