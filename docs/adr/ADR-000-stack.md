# ADR-000 — Stack da fundação

- **Status:** aceito
- **Data:** 2026-12-11
- **Fase:** 0 (esqueleto)

## Contexto

O projeto implementa, do zero e de forma genérica, um sistema de crédito
rotativo com sete áreas de responsabilidade (`customer`, `creditline`,
`account`, `purchase`, `billing`, `payment`, `notification`). As regras dessas
áreas mudam em ritmos diferentes e se cruzam com frequência, então os limites
entre elas precisam ser explícitos e protegidos automaticamente desde o
primeiro commit.

Requisitos que orientam a escolha:

1. limites entre módulos verificáveis por teste, não por convenção;
2. um único deploy e um único banco enquanto não houver motivo para separar;
3. banco relacional com migrations versionadas e testes contra o banco real;
4. versões com suporte público ativo durante a vida do projeto;
5. build reproduzível localmente e na CI sem serviços pagos.

## Decisão

| Componente | Versão adotada | Origem da versão |
|---|---|---|
| Java (Eclipse Temurin) | 25 | `java.version` no `pom.xml` |
| Spring Boot | 4.2.0 | parent do `pom.xml` |
| Spring Framework | 7.1.0 | gerenciado pelo Boot 4.2.0 |
| Spring Modulith | 2.2.0 | BOM importado no `pom.xml` |
| Maven | 3.9+ | exigido pelo `maven-enforcer-plugin` |
| PostgreSQL | 18.7 (`postgres:18.7-alpine`) | `docker-compose.yml` e testes |
| Driver PostgreSQL | 42.7.14 | gerenciado pelo Boot |
| Flyway | 12.11.0 | gerenciado pelo Boot |
| HikariCP | 7.1.0 | gerenciado pelo Boot |
| JUnit Jupiter | 6.1.3 | gerenciado pelo Boot |
| Testcontainers | 2.0.5 | gerenciado pelo Boot |
| JaCoCo | 0.8.16 | `pom.xml` |

Arquitetura: **monólito modular** com Spring Modulith. Cada módulo é um pacote
direto de `com.eriksonwilliam.revolvingcredit`, anotado com
`@ApplicationModule(allowedDependencies = {})`. `ModularityTests` executa
`ApplicationModules.verify()` em todo build.

### Dependências de runtime e por que cada uma existe

| Dependência | Motivo |
|---|---|
| `spring-modulith-starter-core` | detecção dos módulos e anotação `@ApplicationModule` |
| `spring-boot-starter-webmvc` | a aplicação é um serviço de longa duração; sem servidor web o processo termina após subir, e as próximas fases expõem HTTP |
| `spring-boot-starter-actuator` | `/actuator/health/readiness` com verificação do banco, usado no smoke test da CI e no teste de integração |
| `spring-boot-starter-jdbc` | `DataSource` com pool Hikari; nenhum ORM é adotado antes de existir uma entidade |
| `spring-boot-starter-flyway` + `flyway-database-postgresql` | migrations; no Flyway 10+ o suporte a PostgreSQL é um módulo separado |
| `postgresql` (runtime) | driver JDBC |
| `springdoc-openapi-starter-webmvc-ui` 3.3.0 (fase 4) | contrato OpenAPI e Swagger UI em `/docs`, pedidos pela issue #5; a 3.3.0 é compilada sobre o Spring Boot 4.2.0. A alternativa sem dependência, `openapi.json` escrito à mão, ficaria fora de sincronia com os controllers a cada mudança |
| `spring-boot-starter-opentelemetry` (fase 5) | tracing com Micrometer e OpenTelemetry pedido pela issue #6, com exportador OTLP criado só quando há endpoint no ambiente. Escrever propagação de contexto, spans e exportação à mão reproduziria o que o Boot já integra ao Micrometer |
| `spring-modulith-observability-core` (fase 5) | um span por entrada em módulo e a propagação do trace para os listeners assíncronos. Sem ele, cada adaptador e cada listener teria que abrir e propagar o span à mão. Fica de fora o `spring-modulith-starter-insight`, que exporia o endpoint `modulith` no actuator |
| `spring-boot-starter-security` e `spring-boot-starter-security-oauth2-resource-server` (fase 7) | validação stateless de JWT RS256 por JWKS, health público, negação por padrão e resposta 401/403 em `ProblemDetail`; o Boot já integra Nimbus e os pontos de entrada/handler de acesso negado, sem exigir servidor de autorização próprio |
| `nginx:stable-alpine` no compose (fase 7) | publica o JWKS público efêmero em `http://jwks/jwks.json` para o smoke local/CI. Em produção o JWK Set vem do emissor configurado em `AUTH_JWK_SET_URI`; nenhuma chave privada fica no repositório |

Ficaram de fora nesta fase, por não terem uso ainda: Spring Data JPA/JDBC,
registro de publicação de eventos do Modulith (`spring-modulith-starter-jdbc`),
validação, segurança e OpenAPI. Cada uma entra com a fase que precisar dela.
O registro de eventos entrou na fase 1, o springdoc na fase 4 e a segurança
JWT/owner na fase 7; validação por anotação continua fora.

Dependências só de teste da fase 5: `spring-modulith-docs`, o Documenter que gera
os diagramas de módulos conferidos por `ArchitectureDocumentationTests`, e
`opentelemetry-sdk-testing`, o exportador em memória que permite aos testes ler
os spans produzidos.

## Compatibilidade entre versões (evidências)

Verificado em 2026-12-11 no Maven Central e nos POMs publicados:

- `spring-boot-starter-parent` **4.2.0** é a versão GA mais recente
  (`maven-metadata.xml`: `<release>4.2.0</release>`).
- `spring-modulith-bom` **2.2.0** é a versão GA mais recente.
- O POM de `spring-modulith-core:2.2.0` declara `spring-core`/`spring-context`
  **7.1.0**, e o de `spring-modulith-test:2.2.0` declara
  `spring-boot-starter-test` **4.2.0**: o Modulith 2.2.0 foi construído contra
  exatamente o Boot 4.2.0 e o Framework 7.1.0 que este projeto usa.
- O `spring-boot-starter-parent:4.2.0` usa `java.version` 17 como base, ou seja,
  Java 25 está dentro da faixa suportada.
- O `spring-boot-dependencies:4.2.0` gerencia Flyway 12.11.0, PostgreSQL JDBC
  42.7.14, HikariCP 7.1.0, JUnit Jupiter 6.1.3 e Testcontainers 2.0.5; nenhuma
  dessas versões foi sobrescrita.
- `mvn verify` passa com Temurin 25.0.5 e Maven 3.9.6.
- As 71 dependências de runtime resolvidas foram consultadas na base pública
  OSV.dev em 2026-12-11 sem vulnerabilidades conhecidas.

Observação sobre JUnit: o Boot 4 gerencia o **JUnit 6** (Jupiter 6.1.3). A API
de escrita de testes (`org.junit.jupiter.api`) é a mesma do JUnit 5; seguimos a
versão gerenciada para não criar divergência com o Boot.

## Por que não Java 21

Java 21 é tecnicamente suportado pelo Boot 4. A escolha de 25 se apoia em:

- **Janela de suporte maior.** Ambas são LTS, mas o Temurin 25 tem suporte até
  2033-09 e o 21 até 2031-09 (endoflife.date, consultado em 2026-12-11). Um
  projeto que começa agora ganha dois anos antes da próxima migração de LTS.
- **JEP 491 (Java 24): virtual threads sem *pinning* em `synchronized`.** No 21,
  um virtual thread que bloqueia dentro de `synchronized` prende a carrier
  thread. Drivers JDBC e pools usam `synchronized`; no 25 isso deixa de ser um
  limitador para adotar virtual threads em um serviço I/O-bound.
- **JEP 519 (Java 25): compact object headers** como recurso de produto,
  reduzindo o tamanho de cada objeto no heap.
- **APIs finalizadas no 25**: Scoped Values (JEP 506), corpos de construtor
  flexíveis (JEP 513) — útil para validar invariantes de value objects antes de
  `super(...)` — e Stream Gatherers (JEP 485, Java 24).

## Por que não Spring Boot 3.x

- **Fim do suporte open source.** A linha 3.5, última do 3.x, teve suporte OSS
  até 2026-06-30; depois disso só há suporte comercial (endoflife.date,
  consultado em 2026-12-11). Começar um projeto em 2026-12 numa linha sem
  correções públicas é dívida desde o primeiro dia.
- **Spring Modulith 2.x exige Boot 4.** A linha compatível com Boot 3 é a 1.x;
  adotar Boot 3 significaria adotar uma versão do Modulith que também não
  receberá evolução.
- **Spring Framework 7** (base do Boot 4) traz null-safety com JSpecify,
  versionamento de API nativo e Jackson 3; migrar de 3.x para 4.x depois custa
  mais do que começar no 4.
- O Boot 4 modularizou as auto-configurações (`spring-boot-starter-flyway`,
  `spring-boot-starter-webmvc`), o que deixa explícito no `pom.xml` cada
  capacidade que a aplicação usa.

## Consequências

### Positivas

- Violação de limite entre módulos quebra o build (comprovado: uma dependência
  `purchase → account` inserida de propósito fez `ModularityTests` falhar com
  `Allowed targets: none`).
- Testes de integração rodam contra o mesmo PostgreSQL 18.7 do ambiente local,
  sem banco instalado na máquina.
- Todas as versões com suporte público ativo: Boot 4.2 até 2027-12-31 (OSS) e
  Java 25 até 2033-09.
- Configuração sensível vem do ambiente; nada de credencial no repositório.

### Negativas

- **Ecossistema mais novo.** Boot 4 e Jackson 3 mudaram pacotes e artefatos
  (ex.: `LocalServerPort` mudou de módulo); exemplos e
  respostas antigas da comunidade frequentemente não se aplicam.
- **Boot 4.2 tem suporte OSS até 2027-12-31.** O projeto precisará acompanhar
  as minors do Boot 4.x (4.3, 4.4…) para manter suporte público.
- **JDK 25 obrigatório** em máquinas de desenvolvimento e na CI; o build falha
  em versões anteriores de propósito (`maven-enforcer-plugin`).
- **Monólito escala como uma unidade.** Se um módulo exigir escala
  independente, será preciso extraí-lo; os limites verificados reduzem, mas não
  eliminam, esse custo.

## Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| Java 21 + Boot 3.5 + Modulith 1.4 | linha 3.x sem suporte OSS desde 2026-06-30 |
| Java 21 + Boot 4.2 | viável; perde JEP 491 e dois anos de janela LTS sem ganho em troca |
| Java 27 | não é LTS; suporte termina em 2027-03 |
| Microserviços por módulo | sem motivo explícito (time, escala ou deploy independentes); adicionaria rede, consistência eventual e infraestrutura sem benefício nesta fase |
| Pacotes por camada sem Modulith (ArchUnit manual) | exigiria escrever e manter as regras que o Modulith já entrega (detecção de módulos, ciclos, API vs. interno, eventos) |
| Gradle | Maven é suficiente para um único artefato; o `spring-boot-starter-parent` já entrega a configuração de plugins |
| Liquibase | Flyway com SQL puro é mais simples para um único banco PostgreSQL |
| H2 nos testes | diverge do PostgreSQL em tipos, funções e SQL; Testcontainers testa o banco real |
| Spring Data JPA desde já | não há entidade; a escolha entre JPA e JDBC fica para a primeira fase com persistência |

## Referências

- Exemplos do Spring Modulith (`spring-projects/spring-modulith`, licença
  Apache-2.0, ativo): usado como referência da API `ApplicationModules`. Nenhum
  código foi copiado; o teste de modularidade deste projeto segue o uso
  documentado da API.
- Documentação de referência do Spring Modulith:
  <https://docs.spring.io/spring-modulith/reference/>
- Política de suporte do Spring Boot: <https://spring.io/projects/spring-boot#support>
- Ciclo de vida das versões: <https://endoflife.date/spring-boot>,
  <https://endoflife.date/eclipse-temurin>
