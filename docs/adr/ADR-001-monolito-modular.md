# ADR-001 — Monólito modular com Spring Modulith em vez de microsserviços desde o início

- **Status:** aceito
- **Data:** 2026-12-11
- **Fase:** 1 (`customer` + `creditline`)
- **Relacionado:** [ADR-000](ADR-000-stack.md),
  [ADR-002](ADR-002-persistencia-e-eventos-do-customer.md),
  [módulo creditline](../modules/creditline.md),
  [Event Publication Registry](../modules/event-publication-registry.md)

## Contexto

A fase 1 é a primeira em que dois módulos conversam: o `customer` cadastra o
titular e o `creditline` precisa reagir a isso para conceder o limite. É o
ponto em que a forma de integrar módulos deixa de ser hipótese e vira código
que as próximas fases vão copiar.

As forças em jogo:

1. **As regras de crédito ainda estão sendo descobertas.** Limite, compra,
   fatura e pagamento se cruzam (ver README); as fronteiras desenhadas hoje vão
   ser corrigidas, e corrigir fronteira tem que ser barato.
2. **Os limites precisam ser reais**, não convenção: nenhum módulo lê tabela ou
   classe interna de outro.
3. **Não há motivo explícito para separar o deploy**: um único time, nenhuma
   exigência de escala independente e nenhum ciclo de entrega diferente entre
   módulos. Não existe medição de carga deste sistema, e este ADR não usa
   números de produção.
4. Mais de um módulo vai precisar representar dinheiro (`creditline` agora;
   `account`, `purchase`, `billing` e `payment` depois).

## Decisão

### 1. Monólito modular verificado pelo Spring Modulith

Um único processo e um único banco PostgreSQL, com os módulos como pacotes
diretos de `com.eriksonwilliam.revolvingcredit`. A fronteira é imposta no build:

- `ApplicationModules.verify()` (em `ModularityTests`) quebra o build em ciclo,
  acesso a pacote interno ou dependência não declarada;
- cada módulo declara `allowedDependencies`; o grafo esperado está fixado num
  mapa em `ModularityTests`, então uma dependência nova exige mudar o teste;
- regras ArchUnit mantêm o domínio de cada módulo sem Spring e a aplicação sem
  infraestrutura.

### 2. Integração entre módulos por evento de domínio publicado no registro

O `creditline` não chama o `customer` e não lê a tabela `customer`. Ele consome
`CustomerRegistered`, o único tipo público do `customer`, com
`@ApplicationModuleListener`:

- a publicação é gravada pelo Event Publication Registry **na mesma transação**
  do cadastro; se o cadastro faz rollback, a publicação também some;
- o listener roda depois do commit, em transação própria; se falhar, a
  publicação fica `FAILED` no registro para reenvio;
- a entrega é *pelo menos uma vez*, então o consumidor é idempotente: a abertura
  da linha usa `ON CONFLICT (customer_id) DO NOTHING`.

Do lado do `creditline`, só o adapter de entrada
(`infrastructure.CustomerRegisteredListener`) conhece o `customer`; domínio e
aplicação recebem um `UUID`. Uma regra ArchUnit garante isso.

### 3. Fluxo de concessão: linha pendente por evento, aprovação explícita

- `CustomerRegistered` abre a linha em `PENDING`, sem limite.
- `ApproveCreditLimit(customerId, valor, moeda)` aprova com o valor **informado
  por quem chama** e publica `CreditLimitApproved` na mesma transação.
- Duas aprovações simultâneas não geram dois eventos: o `UPDATE` só grava se a
  `version` lida ainda for a do banco; a perdedora falha e sua transação
  (incluindo a publicação) é desfeita.

**A política de crédito, que decide quanto conceder, está fora do escopo.**
Nenhum valor padrão, faixa ou regra de score foi inventado. Ver
[Limitações](#limitações-conhecidas).

### 4. Flyway por módulo, sem FK entre módulos

Cada módulo tem sua pasta de migrations (`db/migration/customer/`,
`db/migration/creditline/`) com numeração global única. `credit_line.customer_id`
é uma referência lógica ao identificador do evento, **sem FK** para `customer`.
Um teste de integração consulta `pg_constraint` e falha se alguma FK ligar
tabelas de donos diferentes; outro falha se surgir tabela sem dono declarado.

### 5. Módulo `shared`, aberto, só com tipos de valor

`Money` (quantia `BigDecimal` com escala 2 e `HALF_EVEN`, moeda ISO 4217;
persistido como `NUMERIC(19,2)` + `CHAR(3)`) vive em
`com.eriksonwilliam.revolvingcredit.shared`, anotado
`@ApplicationModule(type = OPEN)`.

**Por que um módulo compartilhado:** quatro módulos futuros vão precisar do
mesmo conceito de dinheiro. Copiar `Money` para cada um cria cópias que
divergem (escala, arredondamento, validação de moeda) e eventos entre módulos
com representações monetárias diferentes. Um tipo de valor imutável, sem
comportamento de negócio, é o caso clássico de *shared kernel* pequeno.

**Por que `OPEN`:** um módulo aberto não tem parte interna; tudo nele é API.
Isso combina com um pacote que só contém tipos de valor.

**Risco: o `shared` virar depósito.** É o destino comum de pacotes
"compartilhados": utilitários, helpers, DTOs e regras que ninguém sabe onde
colocar, até que todos os módulos dependam de tudo através dele. Mitigações,
todas verificadas no build pelo `ModularityTests`:

| Regra | Teste |
|---|---|
| só `record` ou exceção (nada de classe utilitária, serviço ou bean) | `sharedSoTemRecordsEExcecoes` |
| depende só do JDK (nada de Spring, nada de outro módulo) | `sharedSoDependeDoJdk` |
| sem subpacotes | `sharedNaoTemSubpacotes` |
| é o único módulo aberto | `sharedEhOUnicoModuloAberto` |
| quem usa precisa declarar `"shared"` em `allowedDependencies`, e o grafo está fixado | `dependenciasDiretasSaoSoAsEsperadas` |

Testado: incluir uma classe utilitária no `shared` faz
`sharedSoTemRecordsEExcecoes` falhar. As regras restringem a **forma** do
conteúdo, não o **critério de entrada**. Um record com regra de negócio
disfarçada ainda passaria. O critério fica escrito no `package-info.java`:
entra só tipo de valor puro, usado por mais de um módulo de domínio.

**Ajuste em relação ao plano:** o plano previa
`allowedDependencies = {"customer"}` no `creditline`. Com a lista explícita, o
Spring Modulith 2.2.0 exige declarar também módulos abertos (`verify()`
falhou com `Module 'creditline' depends on module 'shared' ... Allowed targets:
customer`). A declaração ficou `{"customer", "shared"}`. Entre os módulos de
domínio, a única dependência continua sendo `customer`.

## Por que não microsserviços desde o início

| Aspecto | Monólito modular (escolhido) | Microsserviços por módulo |
|---|---|---|
| Fronteira | verificada no build; mover uma classe custa um refactor | contrato de rede; mover responsabilidade custa versionar API, migrar dados e coordenar deploys |
| Consistência entre gravar e publicar | mesma transação do PostgreSQL, comprovada por teste | exige outbox em cada serviço, broker e operação dele |
| Falha parcial | consumidor falha, publicação fica no registro, reenvio no mesmo processo | também rede, timeout, broker indisponível, versões diferentes no ar |
| Infraestrutura | um processo, um banco, um Compose | um deploy, banco e pipeline por serviço, mais broker, descoberta de serviço e tracing distribuído |
| Testes ponta a ponta | um `@SpringBootTest` com Testcontainers | ambiente com vários serviços |

Microsserviços resolveriam problemas que este projeto não tem hoje (escala
independente, times separados, deploys em ritmos distintos) e cobrariam desde o
primeiro dia o custo de sistema distribuído. Se um desses motivos aparecer, a
extração parte de fronteiras e contratos que já existem: o módulo já fala só por
eventos versionados (`version` em cada evento), e a fase 7 prevê externalizar um
evento para broker.

## Consequências

### Positivas

- Fronteiras impostas no build: dependência não declarada, acesso a classe
  interna, domínio com Spring ou `shared` fora da forma quebram `mvn verify`.
- Gravar e publicar são atômicos. Comprovado por teste: dentro da transação
  existe a publicação; depois do rollback, nem ela nem a mudança de negócio.
- O `creditline` funciona só com a API pública do `customer`.
  `CreditLineModuleIT` sobe o módulo sozinho (`@ApplicationModuleTest`
  standalone, sem nenhum bean do `customer`) e publica `CustomerRegistered`
  diretamente.
- Reentrega e concorrência cobertas: evento entregue três vezes abre uma linha
  só, e quatro aprovações simultâneas resultam em uma aprovação e um evento.
- Um processo e um banco para operar, depurar e testar.
- `Money` tem uma única definição de escala, arredondamento e moeda.

### Negativas

- **Escala e falha são do processo inteiro.** Um vazamento de memória no
  `billing` derruba a autorização de compra. Não dá para escalar só um módulo.
- **Um banco compartilhado** permite, tecnicamente, que alguém escreva um
  `JOIN` entre tabelas de módulos. O teste de FK e a revisão pegam a integridade
  referencial, mas nada no banco impede uma consulta cruzada escrita à mão em
  SQL. Schemas ou usuários por módulo são uma evolução possível, ainda não feita.
- **Consistência eventual dentro do processo:** a linha `PENDING` aparece
  depois do commit do cadastro, não junto. Quem cadastra e logo em seguida
  aprova pode receber `CreditLineNotFoundException`.
- **Entrega pelo menos uma vez:** todo consumidor novo precisa ser idempotente;
  a biblioteca não garante isso.
- **O registro cresce:** publicações concluídas ficam na tabela (modo
  `update`); limpeza ainda não configurada.
- **`shared` é acoplamento real:** mudar `Money` afeta todos os módulos que o
  usam e os eventos já gravados no registro (serializados em JSON).
- **Deploy único:** uma mudança em qualquer módulo republica tudo.

## Limitações conhecidas

- **Política de crédito fora do escopo.** Não há regra que decida o valor do
  limite, nem valor padrão. `ApproveCreditLimit` aceita qualquer valor maior
  que zero informado por quem chama. Quem decide (analista, motor de regras,
  outro módulo) está em aberto.
- **Sem revisão, redução ou cancelamento de limite**: a linha vai de `PENDING`
  para `APPROVED` uma única vez.
- **Sem reação à inativação do cliente**: o `customer` não publica evento de
  inativação, então o `creditline` não sabe dela.
- **Sem API HTTP**: os casos de uso são exercitados pelos testes de integração,
  como no `customer` (ADR-002).
- **Escala fixa em 2 casas** para qualquer moeda ISO 4217, inclusive as que têm
  outra quantidade de casas decimais (por exemplo, 0 ou 3).
- **Sem retry automático** de publicações `FAILED` durante a execução; só no
  reinício ou por `FailedEventPublications.resubmit`.

## Alternativas descartadas

| Alternativa | Motivo |
|---|---|
| Microsserviços desde o início | custo de sistema distribuído sem motivo explícito (ver tabela acima) |
| `creditline` consultar o `customer` por API síncrona | acoplaria a disponibilidade e o modelo do `customer`; o evento basta para abrir a linha |
| Limite aprovado automaticamente com valor de configuração | exigiria inventar um número de política de crédito |
| `Money` duplicado em cada módulo | definições que divergem e eventos com representações diferentes |
| Dinheiro em centavos (`long`) | o requisito do projeto é `Money` com `BigDecimal`; centavos também fixariam 2 casas sem tornar isso explícito no tipo |
| `shared` como módulo fechado comum | exigiria escolher um subpacote "API" num pacote que só tem API |
| FK de `credit_line` para `customer` | acoplaria os schemas e a ordem de gravação; a linha nasce de um evento entregue depois do commit |
