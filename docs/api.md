# API HTTP

API mínima da jornada (fase 4): cadastro, limite, compra, fechamento,
pagamento e consultas de conta e de fatura a pagar. Contrato OpenAPI em
`/v3/api-docs`, Swagger UI em `/docs` (springdoc-openapi 3.3.0). Ambos exigem
Bearer JWT, como todas as rotas exceto os health probes.

## Autenticação e autorização

A aplicação é um OAuth2 Resource Server stateless com JWT RS256:

- públicos: somente `GET /actuator/health`, `/actuator/health/liveness` e
  `/actuator/health/readiness`;
- todo o resto, inclusive `/actuator`, `/actuator/metrics`, `/v3/api-docs` e
  `/docs`, exige `Authorization: Bearer <jwt>`;
- o token é validado contra o JWKS de `AUTH_JWK_SET_URI`, com algoritmo RS256,
  emissor exato `AUTH_ISSUER_URI`, `exp`/`nbf` válidos e `sub` não nulo, não
  vazio e não em branco;
- o dono do recurso é sempre o claim `sub` do token validado, nunca um campo do
  corpo, query string ou cabeçalho; `POST /customers` grava esse `sub` na coluna
  `owner_subject` da tabela `customer`;
- as rotas de `creditline`, `account`, `purchase`, `billing` e `payment`
  autorizam pelo dono do cliente associado; cliente inexistente e cliente de
  outro dono devolvem o mesmo `404`, sem revelar existência e sem efeito
  colateral;
- em `POST /payments` a posse da fatura é verificada antes de qualquer efeito ou
  reivindicação da chave de idempotência.

`AUTH_ISSUER_URI` e `AUTH_JWK_SET_URI` vêm do ambiente e não têm valor padrão na
aplicação. Para gerar material efêmero fora do repositório (smoke local/CI):
`scripts/generate-auth-material.sh <diretorio>` e
`scripts/mint-token.sh [subject]`.

## Rotas

| Método e caminho | Módulo | Sucesso | Observação |
|---|---|---|---|
| `POST /customers` | `customer` | 201 `{customerId}` | cria vinculado ao `sub`; a resposta não repete dado pessoal |
| `POST /customers/{customerId}/credit-limit` | `creditline` | 200 `{creditLineId, customerId}` | só o dono; a linha abre por evento depois do cadastro; até lá, 404 |
| `POST /purchases` | `purchase` | 201 `{purchaseId}` nova; 200 replay | só o dono; `Idempotency-Key` (UUID) obrigatório e escopado ao dono; conta abre por evento depois da aprovação |
| `POST /invoices` | `billing` | 200 fatura fechada | só o dono; idempotente pelo ciclo: o mesmo corte devolve a mesma fatura |
| `POST /payments` | `payment` | 201 pagamento novo, 200 repetição | só o dono da fatura; cabeçalho `Idempotency-Key` (UUID) obrigatório |
| `GET /accounts/{customerId}` | `account` | 200 limite, saldo devedor, reservado, disponível | só o dono; leitura sem lock |
| `GET /payable-invoices/{invoiceId}` | `payment` | 200 devido, pago, restante, status | só o dono da fatura; leitura sem lock |

Valores monetários vão como número JSON com no máximo 2 casas e o código ISO
4217 em `currency`. Instantes são ISO-8601 em UTC.

Os controllers ficam em `infrastructure/web` de cada módulo e só traduzem
entrada e saída: chamam o caso de uso do próprio módulo, sem regra de negócio.

## Idempotência da compra

`Idempotency-Key` é gerada por quem chama, uma por intenção de compra, e é
única por `sub` autenticado. A autorização do dono é verificada antes de
consultar ou reivindicar a chave.

| Situação | Resposta | Efeito |
|---|---|---|
| chave nova | 201 `{purchaseId}` | reserva limite e grava uma compra |
| mesma chave do mesmo dono, mesmos dados | 200 com o mesmo `{purchaseId}` | nenhum |
| mesma chave do mesmo dono, qualquer dado diferente | 409 (`reason: KEY_CONFLICT`) | nenhum |
| outro dono usando a mesma chave | independente, sem revelar colisão entre donos | chave separada por dono |
| sem cabeçalho ou cabeçalho que não é UUID | 400 | nenhum |

O pedido comparado inclui cliente, valor e moeda. A reivindicação da chave e a
reserva do limite estão na mesma transação; uma compra recusada não consome a
chave.

## Idempotência do pagamento

`Idempotency-Key` é gerada por quem chama, uma por intenção de pagamento.

| Situação | Resposta | Efeito |
|---|---|---|
| chave nova | 201, `replayed: false` | baixa uma vez |
| mesma chave, mesma fatura, valor e moeda | 200, `replayed: true`, mesmo `paymentId` | nenhum |
| mesma chave, outros dados | 409 | nenhum |
| sem cabeçalho ou cabeçalho que não é UUID | 400 | nenhum |

Detalhes em [payment](modules/payment.md#idempotência-do-pagamento).

## Erros

Todo erro sai como `application/problem+json` (RFC 9457), com `status`,
`title` e `detail`. Recusas com motivo enumerado levam também `reason`.

| Status | Quando |
|---|---|
| 401 | sem `Authorization: Bearer`, token malformado, expirado, com assinatura inválida, emissor errado ou `sub` ausente/em branco; resposta fixa `Não autenticado` e `WWW-Authenticate: Bearer` |
| 403 | token válido, mas política de autorização negou; resposta genérica `Acesso negado`, sem `WWW-Authenticate` nem motivo interno |
| 400 | corpo malformado ou campo obrigatório ausente; id que não é UUID; valor com mais de 2 casas ou módulo ≥ 10^17 (`Money.ofExact`); valor zero ou negativo; dado cadastral inválido |
| 404 | conta, linha de crédito ou fatura a pagar inexistente **ou de outro dono**; compra ou fechamento sem conta (`reason: ACCOUNT_NOT_FOUND`); rota inexistente |
| 409 | cliente já cadastrado com o mesmo e-mail ou documento (sem dizer qual); limite já aprovado; chave de idempotência com outros dados; corte que não é posterior ao último fechado (`reason: CYCLE_END_NOT_AFTER_LAST_CLOSED`) |
| 422 | limite insuficiente ou moeda diferente da conta na compra (`reason`); pagamento acima do saldo da fatura ou em outra moeda; corte no futuro (`reason: CYCLE_END_IN_FUTURE`) |
| 500 | erro inesperado: texto fixo `Erro interno`; a exceção vai para o log, não para a resposta |

Os 401/403 são escritos por `SecurityErrorWriter` (filter chain e handler de
`AccessDeniedException` do method security) sem repetir token, claims, `sub`,
caminho, SQL, pilha ou nome de classe. Cada módulo mapeia os próprios erros num
`@RestControllerAdvice` restrito ao seu pacote web. O handler do pacote raiz
(`ApiErrorHandler`) cuida dos erros do framework, da negativa de method security
e do 500, e não conhece nenhum módulo (`pacoteRaizNaoConheceNenhumModulo`). O
corpo malformado tem detalhe fixo, para não repetir a mensagem do Jackson, que
cita tipos internos. `ApiErrorsIT`, `AuthIT` e `OwnershipIT` conferem em cada
status que o corpo não traz pilha, SQL, nome de classe, pacote, token ou subject.

## Exemplo

```bash
TOKEN=$(bash scripts/mint-token.sh maria)   # material efêmero: veja generate-auth-material.sh
curl -s -X POST localhost:8080/customers -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"name":"Maria Exemplo","email":"maria@example.com","documentCountry":"BR","documentNumber":"ABC123"}'
# {"customerId":"<id>"}

curl -s -X POST localhost:8080/customers/<id>/credit-limit -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"amount":1000.00,"currency":"BRL"}'

curl -s -X POST localhost:8080/purchases -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Idempotency-Key: 7b0f3c52-6a3e-4d7e-9a51-3f7c1b2d9e10' \
  -d '{"customerId":"<cliente>","amount":150.00,"currency":"BRL"}'

curl -s -X POST localhost:8080/payments -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Idempotency-Key: 7b0f3c52-6a3e-4d7e-9a51-3f7c1b2d9e10' \
  -d '{"invoiceId":"<fatura>","amount":150.00,"currency":"BRL"}'
```

A jornada inteira, com as esperas pelos eventos, está em
[`scripts/smoke-journey.sh`](../scripts/smoke-journey.sh), que a CI roda contra
o Docker Compose.

## Limitações

- A autorização é só por dono do cliente/fatura; não há papéis, escopos de
  operador, compartilhamento de conta nem revogação de token.
- Não há listagem, paginação nem consulta de cliente, compra ou notificação.
- `POST /customers` responde 409 para e-mail ou documento repetido sem dizer
  qual; mesmo autenticado, isso confirma que algum dos dois existe para quem
  tenta cadastrar o mesmo dado.
