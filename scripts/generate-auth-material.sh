#!/usr/bin/env bash
# Gera chave RSA, JWKS público e variáveis de autenticação para o smoke local/CI.
# O material fica só no diretório informado (fora do repositório) e é descartável.
#
# Uso: scripts/generate-auth-material.sh /caminho/fora/do/repositorio
# Depois: set -a; source /caminho/fora/do/repositorio/auth.env; set +a
set -euo pipefail

if [ "$#" -ne 1 ]; then
  echo "uso: $0 <diretorio-fora-do-repositorio>" >&2
  exit 2
fi

DIR="$1"
PUBLIC_DIR="$DIR/public"
mkdir -p "$PUBLIC_DIR"
chmod 700 "$DIR"
chmod 755 "$PUBLIC_DIR"

PRIVATE_KEY="$DIR/private.pem"
JWKS_FILE="$PUBLIC_DIR/jwks.json"
KID="${AUTH_KID:-smoke-$(openssl rand -hex 4)}"
ISSUER="${AUTH_ISSUER_URI:-http://revolving-credit.local/issuer}"

openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$PRIVATE_KEY" 2>/dev/null
chmod 600 "$PRIVATE_KEY"

# Expositor público derivado da chave; o expoente padrão do openssl é 65537 (AQAB).
MODULUS_HEX=$(openssl rsa -in "$PRIVATE_KEY" -noout -modulus 2>/dev/null | cut -d= -f2)
MODULUS=$(printf '%s' "$MODULUS_HEX" | xxd -r -p | openssl base64 -A | tr '+/' '-_' | tr -d '=\r\n')

printf '{"keys":[{"kty":"RSA","use":"sig","alg":"RS256","kid":"%s","n":"%s","e":"AQAB"}]}\n' \
  "$KID" "$MODULUS" > "$JWKS_FILE"
chmod 644 "$JWKS_FILE"

# Docker Desktop no Windows só compartilha caminhos nativos (C:/...), não o /tmp do Git Bash.
# Em Linux/macOS, pwd -W não existe e o fallback mantém o caminho POSIX.
HOST_DIR=$(cd "$PUBLIC_DIR" && { pwd -W 2>/dev/null || pwd; })

printf 'JWKS_DIR=%s\nAUTH_PRIVATE_KEY=%s\nAUTH_KID=%s\nAUTH_ISSUER_URI=%s\n' \
  "$HOST_DIR" "$(cd "$DIR" && pwd)/private.pem" "$KID" "$ISSUER" > "$DIR/auth.env"

echo "$DIR"
