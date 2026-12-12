# API HTTP

API mínima da jornada (fase 4): cadastro, limite, compra, fechamento,
pagamento e consultas de conta e de fatura a pagar. Contrato OpenAPI em
`/v3/api-docs`, Swagger UI em `/docs` (springdoc-openapi 3.2.1).

> **Limitação explícita: sem autenticação nem autorização.** Qualquer chamador
> que alcance a porta pode operar qualquer conta. Por isso o `docker-compose.yml`
> publica a aplicação **só em `127.0.0.1`**, inclusive o Swagger UI, e a CI
> confere isso (`docker compose port app 8080`). Autenticação e autorização por
> dono da conta ficam para a issue #12 e são pré-requisito de qualquer
> exposição fora da máquina local. Nenhum usuário, credencial ou vínculo foi
> inventado.

## Rotas

| Método e caminho | Módulo | Sucesso | Observação |
|---|---|---|---|
| `POST /customers` | `customer` | 201 `{customerId}` | a resposta não repete dado pessoal |
| `POST /customers/{customerId}/credit-limit` | `creditline` | 200 `{creditLineId, customerId}` | a linha abre por evento depois do cadastro; até lá, 404 |
| `POST /purchases` | `purchase` | 201 `{purchaseId}` | a conta abre por evento depois da aprovação; até lá, 404 |
| `POST /invoices` | `billing` | 200 fatura fechada | idempotente pelo ciclo: o mesmo corte devolve a mesma fatura |
| `POST /payments` | `payment` | 201 pagamento novo, 200 repetição | cabeçalho `Idempotency-Key` (UUID) obrigatório |
| `GET /accounts/{customerId}` | `account` | 200 limite, saldo devedor, reservado, disponível | leitura sem lock |
| `GET /payable-invoices/{invoiceId}` | `payment` | 200 devido, pago, restante, status | leitura sem lock |

Valores monetários vão como número JSON com no máximo 2 casas e o código ISO
4217 em `currency`. Instantes são ISO-8601 em UTC.

Os controllers ficam em `infrastructure/web` de cada módulo e só traduzem
entrada e saída: chamam o caso de uso do próprio módulo, sem regra de negócio.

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
| 400 | corpo malformado ou campo obrigatório ausente; id que não é UUID; valor com mais de 2 casas ou módulo ≥ 10^17 (`Money.ofExact`); valor zero ou negativo; dado cadastral inválido |
| 404 | conta, linha de crédito ou fatura a pagar inexistente; compra ou fechamento sem conta (`reason: ACCOUNT_NOT_FOUND`); rota inexistente |
| 409 | cliente já cadastrado com o mesmo e-mail ou documento (sem dizer qual); limite já aprovado; chave de idempotência com outros dados; corte que não é posterior ao último fechado (`reason: CYCLE_END_NOT_AFTER_LAST_CLOSED`) |
| 422 | limite insuficiente ou moeda diferente da conta na compra (`reason`); pagamento acima do saldo da fatura ou em outra moeda; corte no futuro (`reason: CYCLE_END_IN_FUTURE`) |
| 500 | erro inesperado: texto fixo `Erro interno`; a exceção vai para o log, não para a resposta |

Cada módulo mapeia os próprios erros num `@RestControllerAdvice` restrito ao
seu pacote web. O handler do pacote raiz (`ApiErrorHandler`) cuida só dos erros
do framework e do 500, e não conhece nenhum módulo
(`pacoteRaizNaoConheceNenhumModulo`). O corpo malformado tem detalhe fixo, para
não repetir a mensagem do Jackson, que cita tipos internos. `ApiErrorsIT`
confere em cada status que o corpo não traz pilha, SQL, nome de classe ou
pacote.

## Exemplo

```bash
curl -s -X POST localhost:8080/customers -H 'Content-Type: application/json' \
  -d '{"name":"Maria Exemplo","email":"maria@example.com","documentCountry":"BR","documentNumber":"ABC123"}'
# {"customerId":"<id>"}

curl -s -X POST localhost:8080/customers/<id>/credit-limit -H 'Content-Type: application/json' \
  -d '{"amount":1000.00,"currency":"BRL"}'

curl -s -X POST localhost:8080/payments -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: 7b0f3c52-6a3e-4d7e-9a51-3f7c1b2d9e10' \
  -d '{"invoiceId":"<fatura>","amount":150.00,"currency":"BRL"}'
```

A jornada inteira, com as esperas pelos eventos, está em
[`scripts/smoke-journey.sh`](../scripts/smoke-journey.sh), que a CI roda contra
o Docker Compose.

## Limitações

- Sem autenticação, autorização, limite de taxa ou CORS configurado (issue #12).
- A compra não tem chave de idempotência: repetir `POST /purchases` cria outra
  compra (issue #12).
- Não há listagem, paginação nem consulta de cliente, compra ou notificação.
- `POST /customers` responde 409 para e-mail ou documento repetido sem dizer
  qual; mesmo assim confirma que algum dos dois existe. Sem autenticação, isso
  não tem mitigação nesta fase.
