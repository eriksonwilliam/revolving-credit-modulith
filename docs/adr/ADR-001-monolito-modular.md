# ADR-001 — Monólito modular com Spring Modulith em vez de microsserviços desde o início

- **Status:** aceito
- **Data:** 2026-12-11
- **Fase:** 1 (`customer` + `creditline`)
- **Relacionado:** [ADR-000](ADR-000-stack.md),
  [ADR-002](ADR-002-eventos-com-registro-transacional.md),
  [ADR-004](ADR-004-money-objeto-de-valor.md),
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

`Money` (`BigDecimal` com escala 2 e `HALF_EVEN`, moeda ISO 4217, persistido
como `NUMERIC(19,2)` + `CHAR(3)`) vive no módulo aberto `shared`, que só pode
conter records e exceções dependentes do JDK. A decisão completa (representação,
aritmética só entre valores da mesma moeda, persistência, o risco de o `shared`
virar depósito e as regras do `ModularityTests` que o limitam) está no
[ADR-004](ADR-004-money-objeto-de-valor.md).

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
- **Autorização só por dono do cliente**: JWT RS256 validado por JWKS e
  vínculo persistido em `customer.owner_subject`; não há papéis, escopos de
  operador, compartilhamento de conta nem revogação de token. O compose continua
  publicando a aplicação só em `127.0.0.1`. Ver [docs/api.md](../api.md).
- Limitações de `Money` (escala fixa, sem câmbio): ver ADR-004.
- **Sem retry automático** de publicações `FAILED` durante a execução; só no
  reinício ou por `FailedEventPublications.resubmit`.

## Alternativas descartadas

| Alternativa | Motivo |
|---|---|
| Microsserviços desde o início | custo de sistema distribuído sem motivo explícito (ver tabela acima) |
| `creditline` consultar o `customer` por API síncrona | acoplaria a disponibilidade e o modelo do `customer`; o evento basta para abrir a linha |
| Limite aprovado automaticamente com valor de configuração | exigiria inventar um número de política de crédito |
| `shared` como módulo fechado comum | exigiria escolher um subpacote "API" num pacote que só tem API |
| FK de `credit_line` para `customer` | acoplaria os schemas e a ordem de gravação; a linha nasce de um evento entregue depois do commit |
