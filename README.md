# revolving-credit-modulith

[![CI](https://github.com/eriksonwilliam/revolving-credit-modulith/actions/workflows/ci.yml/badge.svg)](https://github.com/eriksonwilliam/revolving-credit-modulith/actions/workflows/ci.yml)

## Summary

A modular monolith for a fictional revolving credit platform (the model behind a
credit card), built with Java 25, Spring Boot 4.2 and Spring Modulith 2.2 on
PostgreSQL. Seven domain modules (customer, credit line, account, purchase,
billing, payment and notification) live in one application and one database.
Their boundaries are enforced by tests rather than by convention.

- **Verified boundaries.** `ApplicationModules.verify()` and ArchUnit rules
  break the build on any undeclared dependency or access to another module's
  internals.
- **Transactional domain events.** Events are stored in the same transaction as
  the change through the Spring Modulith event publication registry, and every
  consumer is idempotent.
- **Money as a value object.** Amounts are always `Money` (`BigDecimal`, scale
  2, ISO 4217), never `double`.
- **JWT authentication and owner isolation.** Only health probes are public;
  every other route requires a valid RS256 bearer JWT. A customer is bound to
  the token `sub`, and another owner gets the same `404` as a nonexistent
  resource.
- **The whole journey over HTTP.** Registration, credit limit approval,
  purchase, invoice closing and idempotent payment, with OpenAPI at `/docs`.
- **Observability without personal data.** OpenTelemetry traces across modules
  and async listeners, and business metrics with closed tag sets. A scan test
  proves that spans, metrics and logs carry no personal data or monetary
  amounts.
- **Quality gate.** 100% line and branch coverage enforced in the build;
  integration tests against real PostgreSQL via Testcontainers; a CI smoke test
  that runs the full journey on Docker Compose.
- **Documentation checked against the code.** Architecture decisions are
  recorded in ADR-000 to ADR-005, and the C4 and module diagrams are verified
  against the code.

The domain is fictional and the implementation is original. Interest, fees,
due dates and credit policy are out of scope for v1.0; authentication and
authorization by owner are implemented in issue #12; see
[Limitações](#limitações).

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
| 3 | `billing` (fechamento da fatura e evento `InvoiceClosed`, externalizado para Kafka local) com consumidores idempotentes em `payment` e `notification` | concluída |
| 4 | `payment` (pagamento total e parcial com chave de idempotência, libera limite, evento `PaymentApplied`), `notification` (registro auditável por evento) e API REST mínima com OpenAPI em `/docs` e erros `ProblemDetail` | concluída |
| 5 | observabilidade: health e metrics no actuator, traces Micrometer/OpenTelemetry na jornada, métricas de negócio, logs sem dado pessoal; diagramas de módulos do Documenter e C4 de contexto e contêineres | concluída |
| 6 | README completo, ADR-005 (extração futura do `billing`) e preparação da v1.0 | concluída |
| 7 | JWT RS256, health público, vínculo do cliente ao `sub` e isolamento por dono em toda a jornada | concluída |

## O problema

Crédito rotativo (o modelo de um cartão de crédito) parece simples: um limite,
compras, uma fatura e um pagamento. Mas concentra regras que mudam em ritmos
diferentes e se cruzam o tempo todo:

- o **limite** é concedido e revisado por políticas de crédito;
- cada **compra** consome limite disponível no momento da autorização;
- o **fechamento do ciclo** consolida as compras numa fatura;
- o **pagamento** baixa a fatura e libera limite;
- o titular precisa ser **notificado** de cada um desses fatos.

Quando tudo isso vive num único modelo compartilhado, qualquer mudança em
cobrança quebra autorização de compra, e vice-versa. Este repositório cobre o
ciclo de vida do crédito rotativo mantendo cada uma dessas responsabilidades
isolada.

## Tese: monólito modular com limites verificados

Os limites entre as áreas do domínio devem ser **explícitos e verificados
automaticamente**, e não apenas uma convenção de pastas. Cada módulo:

- expõe só o que declara como API; o resto é interno;
- declara de quais módulos pode depender (`allowedDependencies`);
- se comunica com os demais por eventos de domínio, ou por uma porta síncrona
  da API pública do outro módulo quando a operação precisa ser atômica.

`ModularityTests` executa `ApplicationModules.verify()` e regras ArchUnit a
cada build. Dependência circular, acesso a pacote interno ou dependência não
declarada quebra o build.

O deploy é um só, e o banco também (fronteira de dados por módulo,
[ADR-003](docs/adr/ADR-003-banco-unico-com-fronteira-por-modulo.md)):

- **Transação local entre módulos** quando a operação precisa ser atômica,
  como reservar limite na compra ou transformar reservas em saldo no
  fechamento. Não há saga nem compensação.
- **Isolamento de microsserviço sem custo de rede.** O Spring Modulith dá
  dependências declaradas e eventos entre módulos sem latência, serialização ou
  consistência eventual obrigatória.
- **Caminho de extração preservado.** O
  [ADR-005](docs/adr/ADR-005-billing-como-primeiro-candidato-a-servico.md)
  registra o `billing` como primeiro candidato, o que mudaria e quais sinais
  justificariam extrair.

Não há, hoje, motivo explícito para microsserviços: time separado, escala
independente ou ciclo de deploy distinto. A decisão, com consequências boas e
ruins, está no [ADR-001](docs/adr/ADR-001-monolito-modular.md).

## Arquitetura

Contêineres e módulos (C4 nível 2). As setas tracejadas são eventos de domínio
gravados no registro transacional; as contínuas são chamadas síncronas à API
pública do módulo, na mesma transação.

```mermaid
flowchart TB
    chamador["<b>Quem chama a API</b><br/>[Pessoa ou sistema]"]

    subgraph sistema["Revolving Credit [Sistema de software]"]
        subgraph ctr_app["<b>app</b> [Contêiner: Java 25, Spring Boot 4.2, Spring Modulith 2.2]<br/>API REST com JWT, OpenAPI em /docs; actuator só com health e metrics"]
            mod_customer["<b>customer</b><br/>[Módulo]<br/>Cadastro do cliente e dono do vínculo por sub"]
            mod_creditline["<b>creditline</b><br/>[Módulo]<br/>Linha de crédito e aprovação do limite"]
            mod_account["<b>account</b><br/>[Módulo]<br/>Conta, limite disponível e reserva"]
            mod_purchase["<b>purchase</b><br/>[Módulo]<br/>Autorização e recusa de compra"]
            mod_billing["<b>billing</b><br/>[Módulo]<br/>Fechamento da fatura do ciclo"]
            mod_payment["<b>payment</b><br/>[Módulo]<br/>Pagamento idempotente da fatura"]
            mod_notification["<b>notification</b><br/>[Módulo]<br/>Registro auditável por fato"]
            mod_shared["<b>shared</b><br/>[Módulo compartilhado]<br/>Money; usado por creditline, account,<br/>purchase, billing e payment"]
        end
        ctr_postgres[("<b>postgres</b><br/>[Contêiner: PostgreSQL 18.7]<br/>Tabelas de cada módulo e event_publication,<br/>o registro transacional de eventos")]
        ctr_jwks[("<b>jwks</b><br/>[Contêiner: Nginx; só local/CI]<br/>JWKS público efêmero para validar JWT RS256")]
        ctr_kafka[("<b>kafka</b><br/>[Contêiner: Apache Kafka; só local/CI]<br/>Broker de nó único para InvoiceClosed v1")]
    end

    coletor["<b>Coletor OTLP</b><br/>[Sistema externo, opcional]"]

    chamador -- "HTTP/JSON com Bearer JWT, 127.0.0.1" --> ctr_app

    mod_customer -. "CustomerRegistered" .-> mod_creditline
    mod_creditline -. "CreditLimitApproved" .-> mod_account
    mod_creditline -. "CreditLimitApproved" .-> mod_notification
    mod_payment -. "PaymentApplied" .-> mod_notification

    mod_purchase -- "reserva limite" --> mod_account
    mod_billing -- "fecha o ciclo da conta" --> mod_account
    mod_payment -- "aplica o pagamento na conta" --> mod_account

    ctr_app -- "JDBC; Flyway; eventos gravados<br/>na transação de quem publica" --> ctr_postgres
    ctr_app -- "busca JWKS público (RS256)" --> ctr_jwks
    ctr_app -. "InvoiceClosed v1; chave invoiceId;<br/>grupos payment e notification" .-> ctr_kafka
    ctr_app -. "OTLP/HTTP, opcional" .-> coletor

    classDef pessoa fill:#08427b,stroke:#052e56,color:#ffffff
    classDef modulo fill:#85bbf0,stroke:#5d82a8,color:#000000
    classDef banco fill:#438dd5,stroke:#2e6295,color:#ffffff
    classDef sistemaExterno fill:#999999,stroke:#6b6b6b,color:#ffffff
    class chamador pessoa
    class mod_customer,mod_creditline,mod_account,mod_purchase,mod_billing,mod_payment,mod_notification,mod_shared modulo
    class ctr_postgres banco
    class ctr_jwks,ctr_kafka,coletor sistemaExterno
```

- Contexto, contêineres e legenda completa em
  [docs/architecture/c4.md](docs/architecture/c4.md).
- Diagramas de módulos gerados pelo Spring Modulith Documenter em
  [docs/architecture/modulith/](docs/architecture/modulith/). São PlantUML e o
  GitHub mostra como texto.

Os dois tipos de diagrama são conferidos contra o código por
`C4DocumentationTests` e `ArchitectureDocumentationTests`. Este diagrama do
README é conferido como cópia idêntica do de `c4.md`.

Cada módulo segue a mesma estrutura hexagonal:

```
<módulo>/
├── <API pública>     eventos, portas e exceções que outros módulos podem usar
├── domain/           agregado e objetos de valor, sem Spring
├── application/      casos de uso e portas
└── infrastructure/   JDBC, listeners, adapters Kafka e configuração dos beans
    └── web/          controllers e mapeamento de erros para ProblemDetail
```

| Módulo | Responsabilidade | Documentação |
|---|---|---|
| `customer` | cadastro do titular | [customer](docs/modules/customer.md) |
| `creditline` | linha de crédito e aprovação do limite | [creditline](docs/modules/creditline.md) |
| `account` | conta, limite disponível, reserva e saldo devedor | [account](docs/modules/account.md) |
| `purchase` | autorização e recusa de compra | [purchase](docs/modules/purchase.md) |
| `billing` | fechamento da fatura do ciclo | [billing](docs/modules/billing.md) |
| `payment` | fatura a pagar e pagamento idempotente | [payment](docs/modules/payment.md) |
| `notification` | registro auditável de cada fato | [notification](docs/modules/notification.md) |
| `shared` | módulo aberto, só com tipos de valor puros (`Money`) | [ADR-004](docs/adr/ADR-004-money-objeto-de-valor.md) |

Cada tabela tem um único módulo dono, e as migrations ficam numa pasta por dono
em `src/main/resources/db/migration/` (V1 a V13). Não há chave estrangeira
entre módulos.

## Catálogo de eventos

Eventos internos são gravados em `event_publication` na transação de quem
publica. `InvoiceClosed` também registra a publicação na transação do
fechamento, mas o Modulith externaliza somente esse evento para o Kafka local;
os grupos consumidores são independentes e idempotentes. Detalhes em
[ADR-002](docs/adr/ADR-002-eventos-com-registro-transacional.md) e
[docs/modules/event-publication-registry.md](docs/modules/event-publication-registry.md).

| Evento interno | Produtor | Consumidores Modulith | Versão |
|---|---|---|---|
| `CustomerRegistered` | `customer` | `creditline` | 1 |
| `CreditLimitApproved` | `creditline` | `account`, `notification` | 1 |
| `PaymentApplied` | `payment` | `notification` | 1 |

`InvoiceClosed` segue o contrato JSON v1 em `invoice-closed.v1`, com chave
`invoiceId`, consumido pelos grupos `payment` e `notification`. A mensagem leva
somente `invoiceId`, `customerId`, `cycleEnd`, `total.amount`,
`total.currency`, `purchaseCount`, `occurredAt` e `version`; não inclui nome,
e-mail ou documento. O consumo é pelo menos uma vez; `payment` usa
`ON CONFLICT (invoice_id) DO NOTHING` e `notification` usa
`ON CONFLICT (kind, source_id) DO NOTHING`.

Cada evento carrega `version`. O `payment` recusa uma versão de `InvoiceClosed`
que não conhece: grava a recusa em `payment_rejected_event` sem falhar o
consumo. Falhas técnicas têm quatro tentativas totais por grupo e depois vão
para o tópico `.payment.DLT` ou `.notification.DLT`. O produtor usa o registro
transacional do Modulith, com política de abandono após cinco tentativas de
conclusão; não há reenvio periódico automático enquanto a aplicação está em
execução. O Kafka de nó único é apenas para desenvolvimento e CI; isso não
representa operação ou alta disponibilidade de cluster em produção. A tabela
de eventos internos é conferida contra os listeners Modulith e o
`CURRENT_VERSION` por `ReadmeDocumentationTests`.

## Jornada completa

Toda a jornada roda por HTTP; rotas, erros e idempotência em
[docs/api.md](docs/api.md), e o contrato OpenAPI em `/v3/api-docs` com Swagger
UI em `/docs`.

| Passo | Requisição | Resposta |
|---|---|---|
| 1. Cadastro | `POST /customers` | `201` com `customerId`; a linha de crédito nasce `PENDING` por `CustomerRegistered` |
| 2. Aprovação do limite | `POST /customers/{customerId}/credit-limit` | `200`; a conta abre por `CreditLimitApproved` |
| 3. Compra | `POST /purchases` com `Idempotency-Key` | `201` nova; `200` replay com o mesmo `purchaseId`; `409` mesma chave e outros dados |
| 4. Fechamento do ciclo | `POST /invoices` com `cycleEnd` | `200` com `invoiceId`; reservas viram saldo e `InvoiceClosed` registra a fatura a pagar |
| 5. Fatura a pagar | `GET /payable-invoices/{invoiceId}` | `200` |
| 6. Pagamento | `POST /payments` com `Idempotency-Key` | `201` aplicado; `200` com `replayed: true` na repetição; `409` com a mesma chave e outro corpo |
| 7. Conta | `GET /accounts/{customerId}` | `200` com saldo devedor e disponível |

Os passos 2 e 3 dependem de eventos assíncronos. Logo depois do passo anterior,
a resposta pode ser `404` por um instante; o
[`scripts/smoke-journey.sh`](scripts/smoke-journey.sh) repete a chamada até o
status esperado. Esse script percorre a jornada inteira, inclusive a repetição
idempotente do pagamento, e roda na CI contra o Docker Compose. O smoke também
confirma o aceite da publicação `InvoiceClosed` pelo Kafka no registro do
Modulith e os efeitos persistidos pelos dois grupos consumidores. O contrato
JSON, a chave e a leitura do tópico são verificados nos testes de integração
com Kafka real.

### Autenticação e autorização

- Só `GET /actuator/health`, `/actuator/health/liveness` e
  `/actuator/health/readiness` são públicos. Todo o resto, inclusive `/actuator`,
  `/actuator/metrics`, `/v3/api-docs` e `/docs`, exige `Authorization: Bearer <jwt>`.
- O token precisa ser RS256, ter assinatura válida contra `AUTH_JWK_SET_URI`,
  emissor `AUTH_ISSUER_URI`, `exp` futuro e `sub` não vazio. Token ausente ou
  inválido responde `401` com `ProblemDetail` fixo e `WWW-Authenticate: Bearer`.
- `POST /customers` grava o `sub` do token como dono do cliente. As demais rotas
  da jornada só operam clientes desse dono; cliente de outro dono responde o
  mesmo `404` de cliente inexistente, sem efeito colateral.
- Negativa de política para um token autenticado responde `403` genérico, sem
  detalhes internos. Nenhuma resposta de erro repete token, claims, SQL, pilha ou
  nome de classe.

## Como rodar

### Pré-requisitos

- JDK 25. O build falha com mensagem clara em versões anteriores, via
  `maven-enforcer-plugin`.
- Maven 3.9 ou superior.
- Docker com Docker Compose v2, para os testes de integração e o ambiente
  local.

Não é preciso ter PostgreSQL instalado: os testes usam Testcontainers, e o
ambiente local usa o Docker Compose.

Se o JDK padrão da máquina não for o 25, aponte `JAVA_HOME` para ele antes de
rodar o Maven:

```bash
export JAVA_HOME=/caminho/para/jdk-25          # bash (Linux, macOS, Git Bash)
```

```powershell
$env:JAVA_HOME = "C:\caminho\para\jdk-25"      # PowerShell
```

### Com Docker Compose

```bash
auth_dir=$(mktemp -d)                           # fora do repositório
bash scripts/generate-auth-material.sh "$auth_dir"
set -a; source "$auth_dir/auth.env"; set +a     # JWKS_DIR, AUTH_PRIVATE_KEY, AUTH_KID, AUTH_ISSUER_URI
cp .env.example .env                            # troque POSTGRES_PASSWORD
docker compose up -d --build --wait
curl http://localhost:8080/actuator/health/readiness   # {"status":"UP"}
bash scripts/smoke-journey.sh                   # jornada autenticada completa por HTTP
```

O `docker compose up --wait` aguarda os healthchecks do PostgreSQL, do `jwks`,
do Kafka e da aplicação. O Kafka é um broker de nó único para desenvolvimento e
CI, não uma afirmação de operação de cluster em produção. O `jwks` só publica o
JWK público do material efêmero, no subdiretório público gerado; a chave privada
fica fora dele, no diretório temporário, e é usada por
`scripts/mint-token.sh` para assinar o token curto do smoke. A CI ainda espera
a prontidão em laço antes do smoke.

| Serviço | Porta no host | Observação |
|---|---|---|
| `app` | `8080` (`APP_PORT`) | publicada só em `127.0.0.1`; API exige JWT; aguarda PostgreSQL, `jwks` e Kafka saudáveis |
| `jwks` | `18080` (`JWKS_PORT`) | publicada só em `127.0.0.1`; JWKS público efêmero para local/CI |
| `postgres` | `5432` (`POSTGRES_PORT`) | publicada só em `127.0.0.1` |
| `kafka` | `9092` (`KAFKA_PORT`) | broker de nó único; publicado só em `127.0.0.1` |

Os dados ficam no volume `postgres-data`. Para apagar tudo:
`docker compose down --volumes`. O material em `auth_dir` pode ser apagado
depois do smoke.

### Localmente, com o banco do Compose

```bash
auth_dir=$(mktemp -d)
bash scripts/generate-auth-material.sh "$auth_dir"
set -a; source "$auth_dir/auth.env"; set +a
export AUTH_JWK_SET_URI=http://localhost:18080/jwks.json

cp .env.example .env                   # edite a senha
docker compose up -d postgres jwks kafka # banco, JWKS público e Kafka local

export DB_USERNAME=revolving DB_PASSWORD=<senha do .env>
mvn spring-boot:run -Dspring-boot.run.profiles=local
```

Para chamar a API localmente, gere um token curto com
`TOKEN=$(bash scripts/mint-token.sh meu-usuario)` e envie
`Authorization: Bearer $TOKEN`.

Se a porta 5432 já estiver ocupada na sua máquina, mude `POSTGRES_PORT` no
`.env` e exporte `DB_URL=jdbc:postgresql://localhost:<porta>/revolving_credit`.

Saúde: <http://localhost:8080/actuator/health> (pública). Swagger UI:
<http://localhost:8080/docs> (exige token).

### Configuração

A aplicação lê conexão e validação de token do ambiente e **não sobe** sem elas:

| Variável | Obrigatória | Descrição |
|---|---|---|
| `DB_URL` | sim (opcional no perfil `local`) | URL JDBC do PostgreSQL |
| `DB_USERNAME` | sim | Usuário do banco |
| `DB_PASSWORD` | sim | Senha do banco |
| `AUTH_ISSUER_URI` | sim | Emissor esperado no claim `iss` do JWT; sem valor padrão na aplicação |
| `AUTH_JWK_SET_URI` | sim | URL do JWKS público para validar a assinatura RS256; sem valor padrão na aplicação |
| `DB_POOL_MAX_SIZE` | não (10) | Tamanho máximo do pool Hikari |
| `DB_POOL_MIN_IDLE` | não (2) | Conexões ociosas mínimas |
| `SERVER_PORT` | não (8080) | Porta HTTP |
| `EVENTS_REPUBLISH_ON_RESTART` | não (true) | Reenvia publicações de eventos não concluídas ao subir |
| `OTEL_EXPORTER_OTLP_TRACES_ENDPOINT` | não (ausente) | Coletor OTLP para os traces; sem ela nenhum trace sai do processo |
| `TRACING_SAMPLING_PROBABILITY` | não (1.0) | Fração de traces amostrados; 100% é o padrão local |

Os scripts de smoke usam ainda `JWKS_DIR`, `AUTH_PRIVATE_KEY` e `AUTH_KID`,
gerados por `scripts/generate-auth-material.sh` fora do repositório. O
`docker-compose.yml` aponta `AUTH_JWK_SET_URI` para o serviço `jwks` interno;
`AUTH_ISSUER_URI` e o JWKS continuam vindo do ambiente.

Perfis:

- padrão: logs estruturados (ECS/JSON) e saúde sem detalhes;
- `local`: logs em texto, saúde com detalhes e `DB_URL` apontando para
  `localhost:5432`;
- `test`: conexão fornecida pelo Testcontainers.

Toda a aplicação opera em UTC: a JVM (`-Duser.timezone=UTC`), a sessão do banco
(`SET TIME ZONE 'UTC'` em cada conexão) e a serialização JSON.

Saúde, métricas, traces e logs estão em
[docs/observability.md](docs/observability.md).

### Build e imagem

```bash
mvn verify            # compila, testa, aplica o gate de cobertura e empacota
docker build -t revolving-credit-modulith .
```

A imagem é multi-stage: compila com `maven:3.10.2-eclipse-temurin-25-noble` e
roda em `eclipse-temurin:25.0.5.1_2-jre-noble` com usuário não-root.

## Decisões de arquitetura (ADRs)

| ADR | Decisão |
|---|---|
| [ADR-000](docs/adr/ADR-000-stack.md) | Stack: Java 25, Spring Boot 4.2, Spring Modulith 2.2, PostgreSQL, Flyway, Testcontainers; o motivo de cada dependência |
| [ADR-001](docs/adr/ADR-001-monolito-modular.md) | Monólito modular em vez de microsserviços, com limitações conhecidas |
| [ADR-002](docs/adr/ADR-002-eventos-com-registro-transacional.md) | Eventos de domínio gravados na transação pelo registro do Spring Modulith; listeners idempotentes |
| [ADR-003](docs/adr/ADR-003-banco-unico-com-fronteira-por-modulo.md) | Um PostgreSQL, cada tabela com um módulo dono, sem FK entre módulos |
| [ADR-004](docs/adr/ADR-004-money-objeto-de-valor.md) | Dinheiro sempre como `Money` com `BigDecimal`, escala 2 e moeda ISO 4217 |
| [ADR-005](docs/adr/ADR-005-billing-como-primeiro-candidato-a-servico.md) | `billing` como primeiro candidato a serviço: o que mudaria e quais sinais justificariam extrair |

## Testes

Medição de 2026-12-20, com `mvn clean verify` no fechamento da fase 7:

| Suíte | Testes | Falhas |
|---|---|---|
| Unitários e de arquitetura (Surefire) | 348 | 0 |
| Integração com PostgreSQL 18.7 via Testcontainers (Failsafe) | 194 | 0 |
| Total | 542 | 0 |

O gate exige **100% de linhas e de branches** (JaCoCo, unitários e integração
somados), e o build falha abaixo disso. Na medição: 1492 linhas e 275 branches,
todos cobertos, excluído só o entrypoint `RevolvingCreditApplication`.

```bash
mvn test       # unitários, modularidade e documentação
mvn verify     # tudo, com Docker rodando para o Testcontainers, e o gate de cobertura
```

O que os testes verificam, além do comportamento de cada caso de uso:

- **Modularidade.** `ModularityTests` cobre `ApplicationModules.verify()`, o
  grafo de dependências fixado, a API pública de cada módulo e as regras
  ArchUnit de camadas.
- **Banco.** `DatabaseBootstrapIT` verifica migrations do zero, toda tabela com
  dono e nenhuma FK entre módulos.
- **Propriedades.** Aritmética de `Money`; sequências aleatórias de reservas,
  faturamentos e pagamentos mantendo os invariantes da conta.
- **Eventos.** Publicação na mesma transação, rollback, falha do consumidor,
  reenvio, reentrega idempotente e recuperação depois de reiniciar a aplicação.
- **Concorrência real.** Compras disputando o mesmo limite, fechamentos
  simultâneos do mesmo ciclo, mesma chave de pagamento em paralelo.
- **Autenticação.** `JwtSubjectValidatorTest`, `SecurityErrorWriterTest` e
  `AuthIT` cobrem RS256 via JWKS efêmero, emissor e `sub` obrigatórios, health
  público, `401`/`403` fixos e ausência de token, claims ou subject nas
  respostas; `OwnershipIT` cobre o vínculo ao `sub`, `404` indistinguível para
  outro dono ou recurso inexistente e ausência de efeito colateral.
- **API.** Jornada só por HTTP, e cada status de erro em `ProblemDetail` sem
  pilha, SQL ou nome de classe.
- **Observabilidade.** Trace atravessando módulos e listeners, e métricas por
  resultado. Uma varredura prova que spans, métricas e logs não carregam dado
  pessoal nem valor monetário.
- **Documentação.** Diagramas de módulos e C4 conferidos contra o código;
  links internos e âncoras de todos os `.md`, a tabela de ADRs e o catálogo de
  eventos conferidos por `ReadmeDocumentationTests`.

A CI ([`.github/workflows/ci.yml`](.github/workflows/ci.yml)) roda o
`mvn verify` a cada push e pull request para `main`. Depois, sobe o
`docker-compose.yml` de verdade e executa um smoke com verificações de:

- material JWT efêmero gerado fora do repositório;
- histórico do Flyway até a V13;
- jornada autenticada por HTTP, incluindo `401` sem token e `404` para outro dono;
- actuator restrito a health e metrics (demais endpoints `404` com token);
- porta publicada só em `127.0.0.1`.

## Limitações

O que a v1.0 **não** faz, sem maquiagem:

- **Domínio fictício.** Inspirado no problema real, mas as regras e a
  modelagem são genéricas; não representa nenhum produto nem empregador.
- **Sem juros, encargos nem vencimento.** A fatura é só a soma das compras do
  ciclo: não há juros de rotativo, multa, tarifa, pagamento mínimo, vencimento
  nem calendário de fechamento. O ciclo é identificado por (cliente, corte),
  com o corte informado por quem chama
  ([billing](docs/modules/billing.md)).
- **Política de crédito fora do escopo.** O limite aprovado é o valor
  **informado por quem chama**; não há regra, faixa ou valor padrão que decida
  quanto conceder
  ([ADR-001](docs/adr/ADR-001-monolito-modular.md#limitações-conhecidas)).
- **API só em `127.0.0.1` no compose.** A autenticação JWT e o isolamento por
  dono já valem para todas as rotas, mas o compose continua publicando a
  aplicação, inclusive o Swagger UI, só na interface local; TLS, proxy reverso e
  rate limit não estão incluídos ([docs/api.md](docs/api.md)).
- **Autorização só por dono.** Não há papéis, escopos de operador,
  compartilhamento de conta, revogação de token ou consentimento granular;
  qualquer JWT válido do emissor configurado cria o próprio cliente e opera só
  os recursos dele.
- **Notificação sem envio real.** O `notification` grava um registro auditável
  por fato, sem e-mail, SMS ou push e sem dado pessoal
  ([notification](docs/modules/notification.md)).
- **Pagamento sem saldo credor.** Pagamento acima do saldo da fatura é recusado;
  não há alocação entre faturas ([payment](docs/modules/payment.md)).
- **Sem coletor de traces.** Os traces só saem do processo com um endpoint OTLP
  configurado; o compose não sobe coletor nem visualizador
  ([docs/observability.md](docs/observability.md)).

**Pendências fora desta entrega:**

- nova tentativa automática para falha transitória de consumidor de evento.
  Hoje a publicação fica `FAILED` até reinício ou reenvio manual;
- chave de idempotência na compra.

## Licença

[MIT](LICENSE) — Erikson William.
