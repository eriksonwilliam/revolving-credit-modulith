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
| 3 | `billing` (fechamento da fatura do ciclo, reserva vira saldo devedor, evento `InvoiceClosed`) e consumidor mínimo no `payment` (fatura a pagar, idempotente) | em revisão |

O `notification` continua só como pacote reconhecido pelo Spring Modulith, sem
nenhuma funcionalidade. Ainda não há API HTTP de negócio:
os casos de uso são exercitados pelos testes de integração (decisão no
[ADR-002](docs/adr/ADR-002-eventos-com-registro-transacional.md)).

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

> **Limitação explícita: não há regra de pagamento.** O `payment` só registra a
> fatura a pagar a partir de `InvoiceClosed`. Nada reduz o saldo devedor nem
> libera limite: o disponível é `limite total − saldo devedor − reservado`, e o
> fechamento só move valor do reservado para o saldo. Ver
> [docs/modules/payment.md](docs/modules/payment.md).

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

Os demais declaram `allowedDependencies = {}`. A integração assíncrona é por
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
├── payment/        fatura a pagar (sem regra de pagamento na v1)
├── notification/   comunicação com o titular a partir de eventos
└── shared/         módulo aberto: só tipos de valor puros (Money)
```

Cada pacote tem um `package-info.java` com `@ApplicationModule`, que documenta
a responsabilidade do módulo e fecha suas dependências. `customer`,
`creditline`, `account`, `purchase`, `billing` e `payment` têm implementação,
todos com a mesma estrutura hexagonal:

```
<módulo>/
├── <API pública>     evento (customer, creditline, billing) ou portas e exceções (account)
├── domain/           agregado e objetos de valor, sem Spring
├── application/      casos de uso e portas
└── infrastructure/   JDBC, listeners de eventos, configuração dos beans
```

Detalhes em [customer](docs/modules/customer.md),
[creditline](docs/modules/creditline.md), [account](docs/modules/account.md),
[purchase](docs/modules/purchase.md), [billing](docs/modules/billing.md) e
[payment](docs/modules/payment.md).

Migrations ficam em `src/main/resources/db/migration/`, numa pasta por dono
(`customer/`, `modulith/`, `creditline/`, `account/`, `purchase/`, `billing/`,
`payment/`), com numeração global única: V1 linha de base, V2 `customer`, V3
registro de eventos, V4 `credit_line`, V5 `account` e
`account_limit_reservation`, V6 `purchase`, V7 faturamento no `account`, V8
`invoice` e `invoice_line`, V9 `payable_invoice`. Não há FK entre tabelas de
módulos diferentes; as únicas FKs são internas ao `account` e ao `billing`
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

Saúde da aplicação: <http://localhost:8080/actuator/health>.

## Como executar os testes

```bash
mvn test                          # testes unitários e de modularidade
mvn surefire:test -Dgroups=modularity   # só ModularityTests (após test-compile)
mvn verify                        # tudo, incluindo integração com Testcontainers
```

Testes unitários (Surefire, sem Spring e sem banco):

- domínio de `customer`, `creditline`, `account`, `purchase`, `billing` e
  `payment`: objetos de valor, invariantes dos agregados, registro dos eventos,
  disponível, reserva, faturamento do ciclo (com propriedade sobre sequências
  aleatórias de reservas e faturamentos) e fatura;
- `MoneyTest`: escala 2, `HALF_EVEN`, igualdade, moeda ISO 4217 e propriedades
  da aritmética (elemento neutro, comutatividade, associatividade, inversa);
- casos de uso com fakes escritos à mão para repositório, relógio e publicador;
- `ModularityTests` (tag `modularity`): `ApplicationModules.verify()`, os sete
  módulos de domínio e o `shared` reconhecidos, grafo de dependências fixado,
  API de cada módulo restrita ao evento, regras ArchUnit de camadas e da forma
  do `shared`.

Testes de integração (Failsafe, PostgreSQL 18.7 via Testcontainers):

- `DatabaseBootstrapIT`: migrations V1 a V9, toda tabela com dono declarado,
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
  pagar por evento, reentrega idempotente, evento inválido não grava nada;
- `PaymentFlowIT`: jornada inteira, do cadastro à fatura a pagar.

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
```

| Serviço | Porta no host | Observação |
|---|---|---|
| `app` | `8080` (`APP_PORT`) | aguarda o PostgreSQL ficar saudável |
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
2. **Smoke**: sobe o `docker-compose.yml` de verdade, espera a prontidão e
   confere o histórico do Flyway.

Acompanhe as execuções em
<https://github.com/eriksonwilliam/revolving-credit-modulith/actions>.

## Licença

[MIT](LICENSE) — Erikson William.
