# revolving-credit-modulith

[![CI](https://github.com/eriksonwilliam/revolving-credit-modulith/actions/workflows/ci.yml/badge.svg)](https://github.com/eriksonwilliam/revolving-credit-modulith/actions/workflows/ci.yml)

Monólito modular para uma plataforma de crédito rotativo, escrito em Java com
Spring Boot e Spring Modulith, com os limites arquiteturais verificados por
testes.

> **Implementação independente e genérica.** O domínio é inspirado em problemas
> reais de crédito rotativo, mas todo o código, as regras e a modelagem deste
> repositório são originais. Nenhum código, regra de negócio ou documento de
> empregador, atual ou anterior, foi utilizado.

## Estado atual

| Fase | Entrega | Situação |
|---|---|---|
| 0 | esqueleto: sete módulos, PostgreSQL, Flyway, CI | concluída |
| 1 | `customer` (cadastro e evento `CustomerRegistered`) e `creditline` (linha pendente por evento, aprovação e evento `CreditLimitApproved`) | concluída |
| 2 | `account` (conta aberta por `CreditLimitApproved`, reserva de limite com lock) e `purchase` (autorização e recusa sem efeito colateral) | concluída |
| 3 | `billing` (fechamento da fatura do ciclo, reserva vira saldo devedor, evento `InvoiceClosed`) e consumidor mínimo no `payment` (fatura a pagar, idempotente) | concluída |
| 4 | `payment` (pagamento total e parcial com chave de idempotência, libera limite, evento `PaymentApplied`), `notification` (registro auditável por evento) e API REST mínima com OpenAPI em `/docs` e erros `ProblemDetail` | concluída |
| 5 | observabilidade: health e metrics no actuator, traces Micrometer/OpenTelemetry na jornada, métricas de negócio, logs sem dado pessoal; diagramas de módulos do Documenter e C4 de contexto e contêineres | em revisão |

A jornada inteira roda por HTTP: cadastro, aprovação de limite, compra,
fechamento da fatura, pagamento e consulta da conta. Rotas, erros e
idempotência em [docs/api.md](docs/api.md). Saúde, métricas, traces e logs em
[docs/observability.md](docs/observability.md); arquitetura em C4 e diagramas
de módulos em [docs/architecture/c4.md](docs/architecture/c4.md).

> **Limitação explícita: a política de crédito está fora do escopo.** O
> `creditline` aprova o limite com o valor **informado por quem chama** o caso
> de uso `ApproveCreditLimit`; não existe regra, faixa ou valor padrão que
> decida quanto conceder. Detalhes e demais limitações no
> [ADR-001](docs/adr/ADR-001-monolito-modular.md#limitações-conhecidas).

> **Limitação explícita: juros de rotativo e qualquer encargo estão fora da
> v1.** A fatura é só a soma das compras do ciclo; não há taxa, multa, tarifa
> nem regra de cobrança. O ciclo é identificado por (cliente, corte) informado
> por quem chama: não há calendário de fechamento, agendamento nem vencimento.
> Ver [docs/modules/billing.md](docs/modules/billing.md).

> **Limitação explícita: API sem autenticação.** Qualquer chamador que alcance
> a porta opera qualquer conta. O compose publica a aplicação, inclusive o
> Swagger UI, **só em `127.0.0.1`**. Autenticação e autorização por dono da
> conta ficam para a issue #12, antes de qualquer exposição fora da máquina
> local. Ver [docs/api.md](docs/api.md).

> **Limitação explícita: notificação sem envio.** O `notification` grava um
> registro auditável por fato (limite aprovado, fatura fechada, pagamento
> aplicado), sem e-mail, SMS ou push e sem dado pessoal. Ver
> [docs/modules/notification.md](docs/modules/notification.md).

> **Limitação explícita: pagamento sem saldo credor.** Pagamento acima do saldo
> da fatura é recusado; não há vencimento, pagamento mínimo nem alocação entre
> faturas. Ver [docs/modules/payment.md](docs/modules/payment.md).

> **Limitação explícita: sem coletor de traces.** Os traces só saem do
> processo quando `OTEL_EXPORTER_OTLP_TRACES_ENDPOINT` é configurado; o compose
> não sobe coletor nem visualizador. A amostragem padrão de 100% serve ao uso
> local, e produção pediria menos. Ver
> [docs/observability.md](docs/observability.md).

> **Pendências com destino na issue #12:** nova tentativa automática para
> falha transitória de consumidor de evento (hoje a publicação fica `FAILED`
> até reinício ou reenvio manual); chave de idempotência na compra; CodeQL e
> Dependabot na CI; autenticação e autorização.

## O problema

Crédito rotativo (o modelo de um cartão de crédito) parece simples — um limite,
compras, uma fatura, um pagamento — mas concentra regras que mudam em ritmos
diferentes e se cruzam o tempo todo:

- o **limite** é concedido e revisado por políticas de crédito;
- cada **compra** consome limite disponível no momento da autorização;
- o **fechamento do ciclo** consolida lançamentos e calcula encargos;
- o **pagamento** libera limite e precisa ser alocado entre fatura e saldo;
- o titular precisa ser **notificado** de cada um desses fatos.

Quando tudo isso vive num único modelo compartilhado, qualquer mudança em
cobrança quebra autorização de compra, e vice-versa. O sistema que este
repositório pretende construir resolve o ciclo de vida completo do crédito
rotativo mantendo cada uma dessas responsabilidades isolada.

## Tese arquitetural

Os limites entre as áreas do domínio devem ser **explícitos e verificados
automaticamente**, não apenas uma convenção de pastas. Cada módulo:

- expõe só o que declara como API; o resto é interno;
- declara de quais módulos pode depender (`allowedDependencies`);
- se comunica com os demais preferencialmente por eventos de domínio.

O teste `ModularityTests` executa `ApplicationModules.verify()` a cada build:
dependência circular, acesso a pacote interno ou dependência não declarada
quebra o build. As dependências entre módulos de domínio são só estas, todas
pela API pública do módulo de destino:

| De | Para | Por |
|---|---|---|
| `creditline` | `customer` | evento `CustomerRegistered` |
| `account` | `creditline` | evento `CreditLimitApproved` |
| `purchase` | `account` | porta síncrona `AccountLimits`, na mesma transação da compra |
| `billing` | `account` | porta síncrona `AccountBilling`, na mesma transação do fechamento |
| `payment` | `billing` | evento `InvoiceClosed` |
| `payment` | `account` | porta síncrona `AccountPayments`, na mesma transação do pagamento |
| `notification` | `creditline`, `billing`, `payment` | eventos `CreditLimitApproved`, `InvoiceClosed` e `PaymentApplied` |

O `customer` declara `allowedDependencies = {}`. A integração assíncrona é por
eventos publicados com o
[Event Publication Registry](docs/modules/event-publication-registry.md) do
Spring Modulith, gravados na mesma transação da operação de negócio.

Dinheiro é sempre o tipo de valor `Money` (`BigDecimal`, escala 2,
`HALF_EVEN`, moeda ISO 4217), no módulo aberto `shared`, que só pode conter
records e exceções dependentes do JDK
([ADR-004](docs/adr/ADR-004-money-objeto-de-valor.md)).

## Por que monólito modular

- **Um deploy, um banco, uma transação** quando necessário: as regras de
  crédito ainda estão sendo descobertas, e consistência transacional é barata
  dentro de um processo.
- **Limites fortes sem custo de rede**: o Spring Modulith dá o isolamento que se
  buscaria com microserviços (dependências declaradas, eventos entre módulos)
  sem latência, serialização ou consistência eventual obrigatória.
- **Caminho de extração preservado**: um módulo que precise de escala ou ciclo
  de deploy independentes já tem fronteira e contrato definidos.
- Não há, hoje, motivo explícito para microserviços (time separado, escala
  independente ou ciclo de deploy distinto). A decisão, com consequências boas
  e ruins, está no [ADR-001](docs/adr/ADR-001-monolito-modular.md); a stack, no
  [ADR-000](docs/adr/ADR-000-stack.md); o banco único com fronteira de dados
  por módulo, no [ADR-003](docs/adr/ADR-003-banco-unico-com-fronteira-por-modulo.md).

## Tecnologias

| Tecnologia | Versão | Papel |
|---|---|---|
| Java (Temurin) | 25 | Linguagem e runtime (LTS) |
| Spring Boot | 4.2.0 | Base da aplicação |
| Spring Modulith | 2.2.0 | Detecção e verificação dos módulos; registro de publicação de eventos (JDBC) |
| Maven | 3.9+ | Build |
| PostgreSQL | 18.7 | Banco de dados |
| Flyway | 12.11.0 (gerenciado pelo Boot) | Migrations versionadas |
| JUnit Jupiter | 6.1.3 (gerenciado pelo Boot) | Testes |
| Testcontainers | 2.0.5 (gerenciado pelo Boot) | PostgreSQL real nos testes de integração |
| springdoc-openapi | 3.2.1 | Contrato OpenAPI em `/v3/api-docs` e Swagger UI em `/docs` |
| Micrometer Tracing + OpenTelemetry | gerenciados pelo Boot | Traces da jornada, exportação OTLP opcional |
| JaCoCo | 0.8.16 | Gate de cobertura (linha e branch em 100%) |
| Docker Compose | v2+ | Ambiente local |
| GitHub Actions | — | Integração contínua |

As justificativas e a compatibilidade entre versões estão no
[ADR-000](docs/adr/ADR-000-stack.md).

## Módulos

```
src/main/java/com/eriksonwilliam/revolvingcredit/
├── RevolvingCreditApplication.java
├── customer/       identidade e dados cadastrais do titular
├── creditline/     concessão, revisão e vigência do limite de crédito
├── account/        conta rotativa: saldo devedor e limite disponível
├── purchase/       autorização e registro de compras contra o limite
├── billing/        fechamento da fatura do ciclo (sem encargos na v1)
├── payment/        fatura a pagar e pagamentos idempotentes
├── notification/   registro auditável de notificações, a partir de eventos
└── shared/         módulo aberto: só tipos de valor puros (Money)
```

Cada pacote tem um `package-info.java` com `@ApplicationModule`, que documenta
a responsabilidade do módulo e fecha suas dependências. Os sete módulos de
domínio têm implementação, todos com a mesma estrutura hexagonal:

```
<módulo>/
├── <API pública>     evento (customer, creditline, billing, payment) ou portas e exceções (account)
├── domain/           agregado e objetos de valor, sem Spring
├── application/      casos de uso e portas
└── infrastructure/   JDBC, listeners de eventos, configuração dos beans;
    └── web/          controllers e mapeamento de erros do módulo para ProblemDetail
```

Detalhes em [customer](docs/modules/customer.md),
[creditline](docs/modules/creditline.md), [account](docs/modules/account.md),
[purchase](docs/modules/purchase.md), [billing](docs/modules/billing.md),
[payment](docs/modules/payment.md) e [notification](docs/modules/notification.md).
A API HTTP está em [docs/api.md](docs/api.md).

Migrations ficam em `src/main/resources/db/migration/`, numa pasta por dono
(`customer/`, `modulith/`, `creditline/`, `account/`, `purchase/`, `billing/`,
`payment/`, `notification/`), com numeração global única: V1 linha de base, V2
`customer`, V3 registro de eventos, V4 `credit_line`, V5 `account` e
`account_limit_reservation`, V6 `purchase`, V7 faturamento no `account`, V8
`invoice` e `invoice_line`, V9 `payable_invoice`, V10 `account_payment`, V11
pagamentos (`amount_paid`, `invoice_payment`, `payment_rejected_event`), V12
`notification`. Não há FK entre tabelas de módulos diferentes; as únicas FKs
são internas ao `account`, ao `billing` e ao `payment`
([ADR-003](docs/adr/ADR-003-banco-unico-com-fronteira-por-modulo.md)).

## Pré-requisitos

- JDK 25 (o build falha com mensagem clara em versões anteriores, via
  `maven-enforcer-plugin`)
- Maven 3.9 ou superior
- Docker com Docker Compose v2 (para os testes de integração e o ambiente
  local)

Não é preciso ter PostgreSQL instalado: os testes usam Testcontainers e o
ambiente local usa o Docker Compose.

## Configuração

A aplicação lê a conexão do ambiente e **não sobe** sem ela:

| Variável | Obrigatória | Descrição |
|---|---|---|
| `DB_URL` | sim (opcional no perfil `local`) | URL JDBC do PostgreSQL |
| `DB_USERNAME` | sim | Usuário do banco |
| `DB_PASSWORD` | sim | Senha do banco |
| `DB_POOL_MAX_SIZE` | não (10) | Tamanho máximo do pool Hikari |
| `DB_POOL_MIN_IDLE` | não (2) | Conexões ociosas mínimas |
| `SERVER_PORT` | não (8080) | Porta HTTP |
| `EVENTS_REPUBLISH_ON_RESTART` | não (true) | Reenvia publicações de eventos não concluídas ao subir |

Perfis:

- padrão: logs estruturados (ECS/JSON) e saúde sem detalhes;
- `local`: logs em texto, saúde com detalhes e `DB_URL` apontando para
  `localhost:5432`;
- `test`: conexão fornecida pelo Testcontainers.

Toda a aplicação opera em UTC: a JVM (`-Duser.timezone=UTC`), a sessão do banco
(`SET TIME ZONE 'UTC'` em cada conexão) e a serialização JSON.

## Como executar localmente

```bash
cp .env.example .env          # edite a senha
docker compose up -d postgres # só o banco

export DB_USERNAME=revolving DB_PASSWORD=<senha do .env>
mvn spring-boot:run -Dspring-boot.run.profiles=local
```

Se a porta 5432 já estiver ocupada na sua máquina, mude `POSTGRES_PORT` no
`.env` e exporte `DB_URL=jdbc:postgresql://localhost:<porta>/revolving_credit`.

Saúde da aplicação: <http://localhost:8080/actuator/health>. Swagger UI:
<http://localhost:8080/docs>.

## Como executar os testes

```bash
mvn test                          # testes unitários e de modularidade
mvn surefire:test -Dgroups=modularity   # só ModularityTests (após test-compile)
mvn verify                        # tudo, incluindo integração com Testcontainers
```

Testes unitários (Surefire, sem Spring e sem banco):

- domínio dos sete módulos: objetos de valor, invariantes dos agregados,
  registro dos eventos, disponível, reserva, faturamento do ciclo e pagamento
  (com propriedades sobre sequências aleatórias de reservas, faturamentos e
  pagamentos), fatura a pagar e notificação;
- `MoneyTest`: escala 2, `HALF_EVEN`, igualdade, moeda ISO 4217, entrada
  estrita (`Money.ofExact`: no máximo 2 casas, módulo menor que 10^17) e
  propriedades da aritmética (elemento neutro, comutatividade, associatividade,
  inversa);
- casos de uso com fakes escritos à mão para repositório, relógio e publicador;
- `ModularityTests` (tag `modularity`): `ApplicationModules.verify()`, os sete
  módulos de domínio e o `shared` reconhecidos, grafo de dependências fixado,
  API de cada módulo restrita ao que é publicado, regras ArchUnit de camadas,
  de quem conhece cada módulo, do pacote raiz e da forma do `shared`.

Testes de integração (Failsafe, PostgreSQL 18.7 via Testcontainers):

- `DatabaseBootstrapIT`: migrations V1 a V12, toda tabela com dono declarado,
  nenhuma FK entre módulos, sessão em UTC e prontidão `UP`;
- `CustomerPersistenceIT`: criação e consulta, unicidade de e-mail e documento,
  rejeição de dado inválido e constraints do banco;
- `CustomerEventPublicationIT`: registro da publicação na mesma transação,
  rollback em cada tipo de falha, falha do consumidor e reenvio;
- `CustomerEventRecoveryIT`: publicação pendente entregue depois de reiniciar a
  aplicação;
- `CreditLineEventFlowIT`: cadastro → linha `PENDING` por evento, reentrega
  idempotente, aprovação → `CreditLimitApproved` no registro, rollback, falha do
  consumidor com reenvio e aprovações simultâneas;
- `JdbcCreditLineRepositoryIT`: `NUMERIC(19,2)`, unicidade por cliente,
  concorrência otimista e CHECKs;
- `CreditLineModuleIT`: `@ApplicationModuleTest` do `creditline` sozinho, com
  `Scenario`;
- `AccountModuleIT`: `@ApplicationModuleTest` do `account` sozinho: abertura
  idempotente por evento, reserva e faturamento pelas portas públicas,
  exigência de transação;
- `PurchaseAuthorizationIT`: jornada real até a compra, recusas sem efeito
  colateral, reserva e compra na mesma transação;
- `PurchaseConcurrencyIT`: threads reais disputando o mesmo limite;
- `InvoiceClosingIT`: soma das compras do ciclo, fatura vazia, fechamento
  repetido, cortes inválidos sem efeito, `InvoiceClosed` no registro com
  rollback, falha do consumidor e reenvio;
- `InvoiceClosingConcurrencyIT`: fechamentos simultâneos do mesmo ciclo,
  compras disputando o lock com fechamentos e compra que espera o fechamento
  indo para o ciclo seguinte;
- `PaymentModuleIT`: `@ApplicationModuleTest` do `payment` sozinho: fatura a
  pagar por evento, reentrega idempotente, evento inválido grava a recusa e
  conclui a publicação;
- `PaymentFlowIT`: jornada inteira, do cadastro à fatura a pagar;
- `PaymentIT`: parcial seguido de total libera o limite pelo valor pago, mesma
  chave não baixa duas vezes, conflito de chave, acima do saldo, fatura
  quitada, inexistente, mais de 2 casas, pagamento e evento na mesma transação;
- `PaymentConcurrencyIT`: mesma chave em pedidos simultâneos, pagamentos
  simultâneos da mesma fatura, pagamentos durante o fechamento de novo ciclo;
- `NotificationModuleIT` e `NotificationFlowIT`: o `notification` sozinho e na
  jornada real, uma notificação por fato, reentrega sem duplicar;
- `ApiJourneyIT`: a jornada inteira só por HTTP, numa porta real;
- `ApiErrorsIT`: cada status de erro (400, 404, 409, 422, 500) em
  `ProblemDetail`, sem efeito e sem pilha, SQL ou nome de classe no corpo;
- `OpenApiIT`: rotas no contrato, `Idempotency-Key` obrigatório e Swagger UI
  em `/docs`.

O `mvn verify` aplica o gate de cobertura de 100% de linhas e branches (JaCoCo,
unitários e integração somados); o relatório fica em `target/site/jacoco/`.
O Docker precisa estar rodando para o `mvn verify`.

Para validar o registro de eventos manualmente, veja
[docs/modules/event-publication-registry.md](docs/modules/event-publication-registry.md#como-validar).

## Como subir com Docker Compose

```bash
cp .env.example .env   # troque POSTGRES_PASSWORD
docker compose up -d --build
curl http://localhost:8080/actuator/health/readiness
bash scripts/smoke-journey.sh   # jornada completa por HTTP
```

| Serviço | Porta no host | Observação |
|---|---|---|
| `app` | `8080` (`APP_PORT`) | publicada só em `127.0.0.1` (API sem autenticação); aguarda o PostgreSQL ficar saudável |
| `postgres` | `5432` (`POSTGRES_PORT`) | publicada só em `127.0.0.1` |

Os dados ficam no volume `postgres-data`. Para apagar tudo:
`docker compose down --volumes`.

## Como executar o build

```bash
mvn verify            # compila, testa, aplica o gate de cobertura e empacota
docker build -t revolving-credit-modulith .
```

A imagem é multi-stage: compila com `maven:3.10.2-eclipse-temurin-25-noble` e
roda em `eclipse-temurin:25.0.5.1_2-jre-noble` com usuário não-root.

## Integração contínua

O workflow [`.github/workflows/ci.yml`](.github/workflows/ci.yml) roda a cada
push e pull request para `main`:

1. **Build e testes**: checkout, Java 25 com cache Maven, compilação, testes
   unitários, testes de modularidade e
   `mvn --batch-mode --no-transfer-progress verify` (integração com
   Testcontainers e gate de cobertura).
2. **Smoke**: sobe o `docker-compose.yml` de verdade, espera a prontidão,
   confere o histórico do Flyway, percorre a jornada por HTTP com
   [`scripts/smoke-journey.sh`](scripts/smoke-journey.sh) (inclusive a
   repetição idempotente do pagamento e o Swagger UI) e confere que a porta da
   aplicação está só em `127.0.0.1`.

Acompanhe as execuções em
<https://github.com/eriksonwilliam/revolving-credit-modulith/actions>.

## Licença

[MIT](LICENSE) — Erikson William.
