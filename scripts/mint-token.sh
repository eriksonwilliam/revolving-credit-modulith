#!/usr/bin/env bash
# Emite um JWT RS256 efêmero com a chave e o emissor do ambiente.
#
# Variáveis obrigatórias: AUTH_PRIVATE_KEY, AUTH_KID e AUTH_ISSUER_URI.
# Uso: scripts/mint-token.sh [subject]
set -euo pipefail

: "${AUTH_PRIVATE_KEY:?defina AUTH_PRIVATE_KEY (veja scripts/generate-auth-material.sh)}"
: "${AUTH_KID:?defina AUTH_KID}"
: "${AUTH_ISSUER_URI:?defina AUTH_ISSUER_URI}"

if [ ! -r "$AUTH_PRIVATE_KEY" ]; then
  echo "chave privada ilegível: $AUTH_PRIVATE_KEY" >&2
  exit 1
fi

SUBJECT="${1:-${AUTH_SUBJECT:-smoke-user}}"
BASE64URL() { openssl base64 -A | tr '+/' '-_' | tr -d '=\r\n'; }

NOW=$(date +%s)
EXP=$((NOW + ${AUTH_TOKEN_TTL_SECONDS:-600}))
JTI=$(openssl rand -hex 16)

HEADER=$(printf '{"alg":"RS256","typ":"JWT","kid":"%s"}' "$AUTH_KID" | BASE64URL)
PAYLOAD=$(printf '{"iss":"%s","sub":"%s","iat":%s,"exp":%s,"jti":"%s"}' \
  "$AUTH_ISSUER_URI" "$SUBJECT" "$NOW" "$EXP" "$JTI" | BASE64URL)
SIGNATURE=$(printf '%s' "$HEADER.$PAYLOAD" | openssl dgst -sha256 -sign "$AUTH_PRIVATE_KEY" | BASE64URL)

printf '%s.%s.%s\n' "$HEADER" "$PAYLOAD" "$SIGNATURE"
