# Módulo `customer`

## Responsabilidade

Cadastro do titular do crédito: identidade, dados de contato e situação
cadastral. O módulo é dono do agregado `Customer` e da tabela `customer`.
Nenhum outro módulo acessa essa tabela ou as classes internas; os demais reagem
ao evento publicado [`CustomerRegistered`](#evento-customerregistered).

Fora do escopo: análise de crédito, limite, aprovação, cobrança e emissão ou
validação de token. O módulo guarda o vínculo do cliente com o `sub` do JWT
(`owner_subject`) e implementa a porta raiz `OwnerAuthorization`, que os demais
módulos usam para autorizar pelo dono sem conhecer a tabela `customer`.

## Estrutura de pacotes

```
com.eriksonwilliam.revolvingcredit.customer
├── package-info.java          @ApplicationModule(allowedDependencies = {})
├── CustomerRegistered.java       API pública: único tipo visível a outros módulos
├── domain/                    Java puro: nenhum import de Spring, JDBC ou JPA
│   ├── Customer               agregado raiz
│   ├── CustomerId             UUID
│   ├── CustomerName           objeto de valor
│   ├── EmailAddress           objeto de valor
│   ├── IdentityDocument       objeto de valor (país + número)
│   ├── CustomerStatus         ACTIVE | INACTIVE
│   ├── InvalidCustomerDataException
│   └── CustomerStateException
├── application/               casos de uso e portas
│   ├── CreateCustomer         caso de uso: criar cliente
│   ├── FindCustomer           caso de uso: consultar por identificador
│   ├── CustomerRepository     porta de persistência
│   ├── CustomerIdGenerator    porta de geração de identificador
│   ├── CreateCustomerCommand, CustomerView
│   └── DuplicateCustomerException, CustomerNotFoundException
└── infrastructure/
    ├── JdbcCustomerRepository adapter PostgreSQL (JdbcClient)
    └── CustomerConfiguration  liga casos de uso às implementações
```

As dependências apontam para dentro: `infrastructure → application → domain`.
`ModularityTests` verifica com ArchUnit que o domínio só depende de `java.*` e
do próprio módulo, e que a aplicação não conhece a infraestrutura. A aplicação
usa duas peças do Spring de forma deliberada: `@Transactional` (fronteira
transacional do caso de uso) e `ApplicationEventPublisher` (interface funcional,
substituída por um fake nos testes unitários).

## Modelo de domínio

### Agregado `Customer`

| Atributo | Tipo | Regra |
|---|---|---|
| `id` | `CustomerId` (UUID) | gerado pela aplicação antes de gravar; nunca muda |
| `name` | `CustomerName` | obrigatório; alterável |
| `email` | `EmailAddress` | obrigatório, único; alterável |
| `document` | `IdentityDocument` | obrigatório, único; **nunca muda** |
| `status` | `CustomerStatus` | nasce `ACTIVE` |
| `createdAt` | `Instant` (UTC) | instante do cadastro |
| `updatedAt` | `Instant` (UTC) | igual a `createdAt` no cadastro; avança a cada alteração efetiva |

Invariantes, todas cobertas por teste:

1. todos os atributos sempre presentes;
2. `updatedAt` nunca anterior a `createdAt` e nunca retrocede;
3. alteração para o mesmo valor é ignorada e não mexe em `updatedAt`
   (idempotência);
4. cliente `INACTIVE` não tem nome nem e-mail alterados;
5. desativar é idempotente;
6. o documento não tem método de alteração: é parte da identidade de negócio;
7. igualdade pelo `id`; `toString` não expõe dados pessoais.

Métodos: `register` (cadastro, registra `CustomerRegistered`), `restore`
(reconstrução a partir do banco, sem eventos), `rename`, `changeEmail`,
`deactivate`, `pullDomainEvents`.

`rename`, `changeEmail` e `deactivate` existem no domínio, testados, mas **não
há caso de uso que os exponha** nesta etapa: a missão pediu só criar e
consultar. `INACTIVE` existe para que a situação cadastral tenha significado e
a regra 4 possa ser expressa; ninguém desativa clientes ainda.

### Objetos de valor

**`CustomerName`** — remove espaços nas pontas e colapsa espaços internos; de 2
a 150 caracteres contados em code points (como o `VARCHAR` do PostgreSQL); ao
menos uma letra; sem caracteres de controle.

**`EmailAddress`** — normalizado em minúsculas (forma usada na unicidade).
Validação sintática pragmática, não a gramática completa da RFC 5322: parte
local de até 64 caracteres sem ponto nas pontas ou consecutivo, domínio com ao
menos um ponto e rótulos de até 63 caracteres, total de até 254 (RFC 5321).
Endereços com aspas e IP literal são rejeitados de propósito. Tratar a parte
local como insensível a caixa é uma simplificação consciente: na prática os
provedores não diferenciam, e isso impede duplicidade por caixa.

**`IdentityDocument`** — par (país, número):

- país: código ISO 3166-1 alfa-2, validado contra `Locale.getISOCountries()`;
- número: espaços, pontos, hífens e barras removidos, maiúsculas, de 5 a 20
  letras ou dígitos.

Decisão: **não validar CPF, CNPJ ou qualquer dígito verificador nacional.** O
cadastro aceita documentos de qualquer país com uma regra só; verificar se um
documento existe e pertence à pessoa é papel de um verificador de identidade,
que pode entrar como porta no futuro. O país faz parte da chave porque números
iguais em países diferentes são documentos diferentes.

### Privacidade

- Dados pessoais guardados: nome, e-mail e documento — o mínimo para
  identificar e contatar o titular. Nada de data de nascimento, endereço ou
  telefone enquanto nenhuma regra precisar deles.
- `EmailAddress.toString()` mostra `a***@example.com`;
  `IdentityDocument.toString()` mostra `BR:******78`; `Customer`,
  `CreateCustomerCommand` e `CustomerView` não imprimem dado pessoal.
- Mensagens de exceção nunca repetem o valor recebido.
- O evento `CustomerRegistered` não carrega dado pessoal.
- Verificado: o log completo do `mvn verify` (incluindo as falhas simuladas de
  consumidor) não contém o e-mail, o nome nem o documento usados nos testes.

## Operações disponíveis

| Caso de uso | Entrada | Saída | Erros |
|---|---|---|---|
| `CreateCustomer.execute` | `CreateCustomerCommand(name, email, documentCountry, documentNumber, ownerSubject)` | `UUID` do cliente | `InvalidCustomerDataException`, `DuplicateCustomerException` |
| `FindCustomer.byId` | `UUID` | `CustomerView` | `CustomerNotFoundException` |

HTTP desde a fase 4: `POST /customers` exige Bearer JWT, usa o `sub` como
`ownerSubject` e responde 201 só com o id; `InvalidCustomerDataException` → 400
e `DuplicateCustomerException` → 409 (ver [API](../api.md)). Não há rota de
consulta de cliente, então `CustomerNotFoundException` não chega à borda.

`DuplicateCustomerException` não informa se colidiu o e-mail ou o documento,
para não confirmar a existência de um dado específico.

## Persistência — migration V2

Arquivos:
`src/main/resources/db/migration/customer/V2__create_customer_table.sql` e
`src/main/resources/db/migration/customer/V13__bind_customer_owner.sql`.

| Coluna | Tipo | Observação |
|---|---|---|
| `id` | `UUID` | chave primária |
| `name` | `VARCHAR(150)` | |
| `email` | `VARCHAR(254)` | único; `CHECK (email = lower(email))` |
| `document_country` | `CHAR(2)` | `CHECK` formato `^[A-Z]{2}$` |
| `document_number` | `VARCHAR(20)` | `CHECK` formato `^[A-Z0-9]{5,20}$` |
| `status` | `VARCHAR(16)` | `CHECK IN ('ACTIVE','INACTIVE')` |
| `owner_subject` | `VARCHAR(255)` | `NOT NULL`; `CHECK (btrim(owner_subject) <> '')` (V13) |
| `created_at`, `updated_at` | `TIMESTAMPTZ` | `CHECK (updated_at >= created_at)` |

Decisões:

- **Identificador**: UUID gerado pela aplicação (porta `CustomerIdGenerator`,
  implementada com `UUID.randomUUID()`), para que o agregado tenha identidade
  antes de ser gravado e o evento possa ser criado no próprio domínio.
- **Unicidade**: `customer_email_uk (email)` e
  `customer_document_uk (document_country, document_number)`. A duplicidade é
  detectada pela constraint no insert, não por consulta prévia — consulta e
  insert separados teriam janela de corrida. O adapter traduz
  `DuplicateKeyException` em `DuplicateCustomerException`.
- **Normalização**: feita no domínio; as `CHECK` repetem o formato para que
  nenhum caminho fora da aplicação grave dado fora da regra.
- **Índices**: só os da chave primária e das duas constraints únicas. A única
  consulta existente é por `id`; os índices únicos também servirão a futuras
  buscas por e-mail ou documento.
- **Vínculo com o dono**: `owner_subject` guarda o `sub` do JWT que cadastrou o
  cliente; o vínculo não muda e não aparece em `CustomerView`. A consulta usada
  pela autorização é `exists(id, owner_subject)`, sem trazer dados pessoais.
- **Precisão de tempo**: o relógio da aplicação tem resolução de microssegundos,
  a mesma do `TIMESTAMPTZ`, para que o instante lido seja idêntico ao gravado.
- **Sem FK** para tabelas de outros módulos, nem de outros módulos para esta.
- **Sem ORM**: Spring JDBC com SQL parametrizado (`JdbcClient`); justificativa
  no [ADR-002](../adr/ADR-002-eventos-com-registro-transacional.md).

## Evento `CustomerRegistered`

```java
public record CustomerRegistered(UUID customerId, Instant occurredAt, int version)
```

| Campo | Significado |
|---|---|
| `customerId` | identificador do cliente criado |
| `occurredAt` | instante do cadastro (UTC), igual ao `createdAt` |
| `version` | versão do contrato; hoje `1` (`CustomerRegistered.CURRENT_VERSION`) |

- **Quando**: registrado pelo agregado em `Customer.register` e publicado por
  `CreateCustomer` na mesma transação que grava o cliente. Se a transação
  falhar, o evento não existe.
- **Sem dados pessoais**: nome, e-mail e documento ficam fora. O evento é
  serializado em JSON na tabela `event_publication`; o teste
  `eventoSerializadoNoRegistroNaoContemDadosPessoais` comprova.
- **Evolução**: só mudanças aditivas na mesma versão. Mudança incompatível
  incrementa `version`. Consumidores devem ignorar campos desconhecidos e tolerar
  versões que não conhecem.
- **Idempotência**: a entrega é **pelo menos uma vez**, nunca "exatamente uma
  vez". Consumidores devem ser idempotentes; `customerId` serve como chave, já
  que cada cliente é criado uma única vez.
- **Localização**: pacote raiz do módulo, a única parte visível a outros
  módulos (verificado em `ModularityTests.customerPublicaSoOEventoComoApi`).

O funcionamento do registro de publicações está em
[event-publication-registry.md](event-publication-registry.md).

## Testes

| Classe | Tipo | O que cobre |
|---|---|---|
| `CustomerNameTest`, `EmailAddressTest`, `IdentityDocumentTest`, `CustomerIdTest` | unitário | normalização, limites, rejeições, mascaramento |
| `CustomerTest` | unitário | cadastro, evento, reconstrução, alterações, datas, inativação, igualdade |
| `CustomerRegisteredTest` | unitário | versão do contrato, campos obrigatórios, ausência de dados pessoais |
| `CreateCustomerTest`, `FindCustomerTest` | unitário (fakes) | criação, publicação, duplicidade, dado inválido, consulta, inexistente |
| `CustomerPersistenceIT` | integração | PostgreSQL real: ida e volta, unicidade, constraints |
| `CustomerEventPublicationIT` | integração | registro transacional, rollback, falha de consumidor, reenvio |
| `CustomerEventRecoveryIT` | integração | reinicialização com publicação pendente |

```bash
mvn test     # unitários e modularidade
mvn verify   # tudo, com Testcontainers e gate de cobertura
```
