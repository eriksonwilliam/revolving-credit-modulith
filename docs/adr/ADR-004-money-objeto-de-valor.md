# ADR-004 — `Money` como objeto de valor no módulo aberto `shared`

- **Status:** aceito
- **Data:** 2026-12-11
- **Fase:** 2 (`account` + `purchase`); entrada estrita acrescentada na fase 4; a decisão nasceu na fase 1, na seção 5 do
  [ADR-001](ADR-001-monolito-modular.md), e foi trazida para cá com a aritmética
  que a fase 2 exigiu.
- **Relacionado:** [ADR-001](ADR-001-monolito-modular.md),
  [módulo account](../modules/account.md), [módulo purchase](../modules/purchase.md)

## Contexto

Dinheiro aparece em quase todos os módulos: o limite aprovado (`creditline`), o
limite total, o saldo devedor e o reservado (`account`), o valor da compra
(`purchase`) e, nas próximas fases, fatura e pagamento. Na fase 2 o dinheiro
passou a ser **calculado**, não só transportado: o disponível é
`limite total - saldo devedor - reservado`, e a reserva compara e soma valores.

Requisitos do projeto: dinheiro é sempre o objeto de valor `Money` com
`BigDecimal`, nunca `double`.

## Decisão

### Representação

`com.eriksonwilliam.revolvingcredit.shared.Money` é um `record` imutável:

| Componente | Regra |
|---|---|
| `amount` | `BigDecimal`, sempre normalizado para **escala 2** com `RoundingMode.HALF_EVEN` (arredondamento bancário) |
| `currency` | `java.util.Currency`, código ISO 4217; `Money.of` aceita só três letras maiúsculas que existam no ISO 4217 |

A normalização na construção faz `10`, `10.0` e `10.00` serem o mesmo valor:
a igualdade e o `hashCode` do record funcionam sem `compareTo`. Quantia ou
moeda ausente e código inválido lançam `InvalidMoneyException`.

### Aritmética: só entre valores da mesma moeda

| Operação | Resultado |
|---|---|
| `Money.zero(currency)` | `0.00` na moeda |
| `plus(other)` / `minus(other)` | novo `Money`, escala 2 |
| `isGreaterThan(other)` | comparação pela quantia |
| `isPositive()` / `isNegative()` | sinal |

Moedas diferentes em `plus`, `minus` ou `isGreaterThan` lançam
`CurrencyMismatchException` (com `expected()` e `actual()`). Não existe
conversão de câmbio, e o tipo não tenta adivinhar uma. Operando ausente lança
`InvalidMoneyException`.

Propriedades verificadas em `MoneyTest` sobre um conjunto de amostras:
`zero` é elemento neutro, a soma é comutativa e associativa, `minus` desfaz
`plus`, a comparação é antissimétrica e a normalização é idempotente.

### Entrada estrita: `Money.ofExact` (fase 4)

Valor vindo de fora (comando, requisição HTTP) é criado com `Money.ofExact`,
que **recusa** em vez de arredondar:

- mais de 2 casas decimais significativas (`10.005`): `InvalidMoneyException`;
  `10.500` é aceito, porque é o mesmo valor que `10.50`;
- módulo maior ou igual a `Money.INPUT_LIMIT` = 10^17: `InvalidMoneyException`.
  O teto vem das colunas `NUMERIC(19,2)`, que guardam 17 dígitos inteiros;
  sem ele, o estouro apareceria como erro do banco.

`Money.of` com `HALF_EVEN` continua para valores calculados internamente.
Usam `ofExact`: aprovação de limite, compra e pagamento. Na borda HTTP o erro
vira 400 `ProblemDetail`, sem efeito.

### Persistência

`NUMERIC(19,2)` para a quantia e `CHAR(3)` para a moeda, com CHECK
`~ '^[A-Z]{3}$'`. Uma tabela com vários valores que precisam estar na mesma
moeda usa **uma única coluna de moeda**. Exemplo: `account` tem `currency` para
`total_limit`, `outstanding_balance` e `reserved_amount`, então a invariante
vira estrutura.

### Onde mora: módulo `shared`, aberto, só com tipos de valor

- `@ApplicationModule(type = OPEN)`: um módulo aberto não tem parte interna,
  tudo nele é API, o que combina com um pacote de tipos de valor.
- Quem usa declara `"shared"` em `allowedDependencies`. O Spring Modulith 2.2.0
  exige isso quando a lista é explícita.
- Conteúdo hoje: `Money`, `InvalidMoneyException`, `CurrencyMismatchException`.

**Risco: o `shared` virar depósito** de utilitários, helpers, DTOs e regras sem
dono, até que todos os módulos dependam de tudo através dele. Mitigações
verificadas no build pelo `ModularityTests`:

| Regra | Teste |
|---|---|
| só `record` ou exceção (nada de classe utilitária, serviço ou bean) | `sharedSoTemRecordsEExcecoes` |
| depende só do JDK (nada de Spring, nada de outro módulo) | `sharedSoDependeDoJdk` |
| sem subpacotes | `sharedNaoTemSubpacotes` |
| é o único módulo aberto | `sharedEhOUnicoModuloAberto` |
| grafo de dependências fixado | `dependenciasDiretasSaoSoAsEsperadas` |

Testado na fase 1: uma classe utilitária no `shared` faz
`sharedSoTemRecordsEExcecoes` falhar. As regras restringem a **forma**, não o
**critério**. Um record com regra de negócio disfarçada ainda passaria. O
critério fica no `package-info.java`: entra só tipo de valor puro, usado por mais
de um módulo de domínio. A aritmética desta fase entrou como **métodos do
próprio `Money`**, não como classe utilitária.

## Consequências

### Positivas

- Uma única definição de escala, arredondamento, moeda e aritmética para todos
  os módulos e para os eventos entre eles.
- Erro de moeda misturada aparece na hora, como exceção tipada, em vez de soma
  silenciosa de reais com dólares.
- Igualdade por valor sem armadilha de escala do `BigDecimal`
  (`new BigDecimal("10").equals(new BigDecimal("10.00"))` é `false`; com `Money`
  é `true`).
- O tipo atravessa o registro de eventos: `CreditLimitApproved` é serializado
  em JSON e volta igual no reenvio (`falhaDoConsumidorMantemAAprovacaoEPermiteReenvio`).

### Negativas

- **Acoplamento real:** mudar `Money` afeta todos os módulos e os eventos já
  gravados no registro. Mudança de representação exige compatibilidade com o
  JSON existente.
- **Arredondamento na construção:** quem passar `0.125` recebe `0.12` sem aviso.
  É a regra escolhida (bancária), mas esconde entrada com mais casas.
- **Escala fixa em 2** para qualquer moeda.
- `BigDecimal` custa mais que aritmética de inteiros. Sem medição neste
  projeto; não é limitador hoje.

## Limitações conhecidas

- **Escala fixa em 2 casas** para qualquer moeda ISO 4217, inclusive as que têm
  outra quantidade de casas decimais (por exemplo, 0 ou 3).
- **Sem câmbio** e sem operação entre moedas.
- **Sem multiplicação, divisão ou percentual.** Juros e encargos (fase 3) vão
  exigir decidir a regra de arredondamento dessas operações; não foi
  antecipado aqui.
- O JSON do evento inclui as propriedades derivadas `positive` e `negative`,
  ignoradas na desserialização. Não fazem parte do contrato.

## Alternativas descartadas

| Alternativa | Motivo |
|---|---|
| `double` / `float` | proibido pelo requisito; erro de representação binária em valores decimais |
| Centavos em `long` | o requisito é `Money` com `BigDecimal`; centavos também fixariam 2 casas sem tornar isso explícito no tipo |
| `BigDecimal` cru nos módulos | cada módulo escolheria escala e arredondamento; `equals` dependente de escala |
| Biblioteca de dinheiro (JSR 354 / Moneta) | dependência nova para o que cabe em um record pequeno; o projeto prefere a biblioteca padrão |
| `Money` duplicado em cada módulo | definições que divergem e eventos com representações diferentes |
| Classe utilitária `MoneyUtils` no `shared` | exatamente o "depósito" que as regras proíbem; a aritmética pertence ao tipo |
