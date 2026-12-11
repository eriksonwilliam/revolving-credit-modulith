# revolving-credit-modulith

[![CI](https://github.com/eriksonwilliam/revolving-credit-modulith/actions/workflows/ci.yml/badge.svg)](https://github.com/eriksonwilliam/revolving-credit-modulith/actions/workflows/ci.yml)

Monólito modular para uma plataforma de crédito rotativo, escrito em Java com
Spring Boot e Spring Modulith, com os limites arquiteturais verificados por
testes.

> **Implementação independente e genérica.** O domínio é inspirado em problemas
> reais de crédito rotativo, mas todo o código, as regras e a modelagem deste
> repositório são originais. Nenhum código, regra de negócio ou documento de
> empregador, atual ou anterior, foi utilizado.

## Estado atual: Fase 0 (esqueleto)

Esta fase entrega **só a fundação técnica**: os sete módulos existem como
pacotes reconhecidos e isolados pelo Spring Modulith, o banco sobe com Flyway e
a CI valida tudo. **Nenhuma funcionalidade de negócio foi implementada ainda.**
Não há endpoints de domínio, entidades nem tabelas de negócio.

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
quebra o build. Nesta fase todos os módulos declaram `allowedDependencies = {}`
— nenhum pode depender de outro até que uma fase futura abra essa dependência
de forma explícita.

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
  independente ou ciclo de deploy distinto). A decisão está registrada no
  [ADR-000](docs/adr/ADR-000-stack.md).

## Tecnologias

| Tecnologia | Versão | Papel |
|---|---|---|
| Java (Temurin) | 25 | Linguagem e runtime (LTS) |
| Spring Boot | 4.2.0 | Base da aplicação |
| Spring Modulith | 2.2.0 | Detecção e verificação dos módulos |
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
├── billing/        fechamento de ciclo, encargos e emissão de fatura
├── payment/        recebimento e alocação de pagamentos
└── notification/   comunicação com o titular a partir de eventos
```

Cada pacote contém apenas um `package-info.java` com `@ApplicationModule`,
que documenta a responsabilidade do módulo e fecha suas dependências.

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

- `ModularityTests` (Surefire): executa `ApplicationModules.verify()` e confere
  que os sete módulos são reconhecidos.
- `DatabaseBootstrapIT` (Failsafe): sobe a aplicação inteira contra um
  PostgreSQL 18.7 em container e verifica que o Flyway aplicou a linha de base,
  que não existem tabelas de negócio, que a sessão está em UTC e que a
  prontidão (`/actuator/health/readiness`) responde `UP`.

O Docker precisa estar rodando para o `mvn verify`.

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
