#!/usr/bin/env bash
# Smoke da jornada contra a aplicação em execução (docker compose).
# Além do fluxo HTTP, verifica que o Modulith confirmou a publicação no Kafka
# e que os dois grupos consumidores persistiram seus efeitos.
#
# Exige AUTH_PRIVATE_KEY, AUTH_KID e AUTH_ISSUER_URI (veja generate-auth-material.sh).
# Uso: scripts/smoke-journey.sh [url-base]   (padrão: http://localhost:8080)
set -euo pipefail

BASE="${1:-http://localhost:8080}"
TENTATIVAS=30
SCRIPT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)

falhar() { echo "FALHA: $*" >&2; exit 1; }

# Campo de texto de um JSON plano: "nome":"valor".
campo() { grep -o "\"$1\":\"[^\"]*\"" | head -1 | cut -d'"' -f4; }

uuid() {
  local h; h=$(openssl rand -hex 16)
  echo "${h:0:8}-${h:8:4}-4${h:13:3}-a${h:17:3}-${h:20:12}"
}

# requisicao MÉTODO CAMINHO [CORPO] [CABEÇALHO]: imprime o corpo e, na última linha, o status.
requisicao() {
  local args=(-sS -X "$1" "$BASE$2" -H 'Content-Type: application/json'
    -H "Authorization: Bearer $TOKEN" -w '\n%{http_code}')
  [ -n "${3:-}" ] && args+=(-d "$3")
  [ -n "${4:-}" ] && args+=(-H "$4")
  curl "${args[@]}"
}

consulta_db() {
  docker compose exec -T postgres sh -c \
    'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -tA -c "$1"' -- "$1"
}

# esperar STATUS MÉTODO CAMINHO [CORPO] [CABEÇALHO]: repete até o status; a linha e a conta abrem por evento.
esperar() {
  local esperado=$1; shift
  local resposta
  for _ in $(seq 1 "$TENTATIVAS"); do
    resposta=$(requisicao "$@")
    if [ "$(tail -n1 <<<"$resposta")" = "$esperado" ]; then
      sed '$d' <<<"$resposta"; return 0
    fi
    sleep 1
  done
  falhar "$1 $2 não respondeu $esperado: $resposta"
}

sufixo=$(openssl rand -hex 6 | tr 'a-f' 'A-F')
TOKEN=$(bash "$SCRIPT_DIR/mint-token.sh" "smoke-${sufixo,,}")
OUTRO_TOKEN=$(bash "$SCRIPT_DIR/mint-token.sh" "outro-${sufixo,,}")

[ "$(curl -sS -o /dev/null -w '%{http_code}' "$BASE/accounts/$(uuid)")" = "401" ] \
  || falhar "rota protegida respondeu sem token"

cliente=$(esperar 201 POST /customers \
  "{\"name\":\"Cliente Smoke\",\"email\":\"smoke${sufixo,,}@example.com\",\"documentCountry\":\"BR\",\"documentNumber\":\"$sufixo\"}" \
  | campo customerId)
echo "cliente $cliente"

esperar 200 POST "/customers/$cliente/credit-limit" '{"amount":1000.00,"currency":"BRL"}' >/dev/null
chave_compra=$(uuid)
esperar 201 POST /purchases "{\"customerId\":\"$cliente\",\"amount\":400.00,\"currency\":\"BRL\"}" \
  "Idempotency-Key: $chave_compra" >/dev/null
echo "limite aprovado e compra autorizada"

sleep 1
corte=$(date -u +%Y-%m-%dT%H:%M:%S.%6NZ)
fatura=$(esperar 200 POST /invoices "{\"customerId\":\"$cliente\",\"cycleEnd\":\"$corte\"}" | campo invoiceId)
esperar 200 GET "/payable-invoices/$fatura" >/dev/null
echo "fatura $fatura fechada e registrada para pagamento"

for _ in $(seq 1 "$TENTATIVAS"); do
  publicacao=$(consulta_db "select count(*) from event_publication where event_type = 'com.eriksonwilliam.revolvingcredit.billing.InvoiceClosed' and serialized_event like '%$fatura%' and status = 'COMPLETED'" | tr -d '[:space:]')
  notificacao=$(consulta_db "select count(*) from notification where kind = 'INVOICE_CLOSED' and source_id = '$fatura'" | tr -d '[:space:]')
  if [ "$publicacao" = "1" ] && [ "$notificacao" = "1" ]; then break; fi
  sleep 1
done
[ "$publicacao" = "1" ] || falhar "Kafka não confirmou a publicação de InvoiceClosed"
[ "$notificacao" = "1" ] || falhar "grupo notification não registrou InvoiceClosed"
echo "InvoiceClosed confirmado pelo Kafka e processado pelos grupos payment e notification"

chave=$(uuid)
pagamento="{\"invoiceId\":\"$fatura\",\"amount\":400.00,\"currency\":\"BRL\"}"
esperar 201 POST /payments "$pagamento" "Idempotency-Key: $chave" | grep -q '"status":"PAID"' \
  || falhar "pagamento total não quitou a fatura"
esperar 200 POST /payments "$pagamento" "Idempotency-Key: $chave" | grep -q '"replayed":true' \
  || falhar "repetição do pagamento não foi reconhecida"
echo "pagamento aplicado uma vez, repetição idempotente"

conta=$(esperar 200 GET "/accounts/$cliente")
grep -q '"outstandingBalance":0.00' <<<"$conta" || falhar "saldo devedor não zerou: $conta"
grep -q '"available":1000.00' <<<"$conta" || falhar "disponível não voltou ao limite: $conta"
echo "conta quitada: $conta"

[ "$(curl -sS -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $OUTRO_TOKEN" \
  "$BASE/accounts/$cliente")" = "404" ] || falhar "outro dono não recebeu 404"
echo "outro dono recebeu 404 sem distinguir cliente inexistente"

esperar 200 GET /v3/api-docs | grep -q '"/payments"' || falhar "contrato OpenAPI sem /payments"
[ "$(curl -sSL -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $TOKEN" "$BASE/docs")" = "200" ] \
  || falhar "Swagger UI fora de /docs"
echo "OpenAPI autenticado em /v3/api-docs e Swagger UI em /docs"
echo "smoke da jornada OK"
