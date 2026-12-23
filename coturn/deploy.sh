#!/usr/bin/env bash
set -euo pipefail

# Renders turnserver.conf from turnserver.conf.template using .env.coturn and launches Coturn via Docker Compose.
# Never echoes secrets to stdout.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ENV_FILE="${SCRIPT_DIR}/.env.coturn"
TEMPLATE="${SCRIPT_DIR}/turnserver.conf.template"
OUTPUT="${SCRIPT_DIR}/turnserver.conf"

if [[ ! -f "${ENV_FILE}" ]]; then
  echo "Missing ${ENV_FILE}. Copy .env.coturn.example to .env.coturn and fill in your real VPS values." >&2
  exit 1
fi

set -a
# shellcheck disable=SC1090
source "${ENV_FILE}"
set +a

required_vars=(
  TURN_DOMAIN
  TURN_EXTERNAL_IP
  TURN_REALM
  TURN_LISTENING_PORT
  TURN_TLS_PORT
  TURN_MIN_PORT
  TURN_MAX_PORT
  TURN_STATIC_AUTH_SECRET
)

for var in "${required_vars[@]}"; do
  val="${!var:-}"
  if [[ -z "${val}" || "${val}" == REPLACE_* ]]; then
    echo "Error: ${var} is unset or still uses a placeholder in ${ENV_FILE}." >&2
    exit 1
  fi
done

CERT_PATH="/etc/letsencrypt/live/${TURN_DOMAIN}/fullchain.pem"
KEY_PATH="/etc/letsencrypt/live/${TURN_DOMAIN}/privkey.pem"
if [[ ! -f "${CERT_PATH}" || ! -f "${KEY_PATH}" ]]; then
  echo "Error: TLS certificate not found at ${CERT_PATH}." >&2
  echo "Run: sudo certbot certonly --standalone -d ${TURN_DOMAIN}" >&2
  exit 1
fi

command -v envsubst >/dev/null 2>&1 || {
  echo "Error: envsubst is required (install package 'gettext-base')." >&2
  exit 1
}

mkdir -p "${SCRIPT_DIR}/logs"
umask 077
envsubst '${TURN_DOMAIN} ${TURN_EXTERNAL_IP} ${TURN_REALM} ${TURN_LISTENING_PORT} ${TURN_TLS_PORT} ${TURN_MIN_PORT} ${TURN_MAX_PORT} ${TURN_STATIC_AUTH_SECRET}' \
  < "${TEMPLATE}" > "${OUTPUT}"
chmod 600 "${OUTPUT}"

echo "Rendered ${OUTPUT} cleanly (permissions 600)."

if command -v docker >/dev/null 2>&1 && docker compose version >/dev/null 2>&1; then
  docker compose -f "${SCRIPT_DIR}/docker-compose.yml" up -d
  echo "Coturn container started."
else
  echo "Docker Compose not found. Install Docker or copy ${OUTPUT} to /etc/turnserver.conf and restart systemd service 'coturn'."
fi

echo ""
echo "Firewall ports that must be open on your VPS:"
echo "  - ${TURN_LISTENING_PORT}/udp and ${TURN_LISTENING_PORT}/tcp (STUN/TURN)"
echo "  - ${TURN_TLS_PORT}/tcp and ${TURN_TLS_PORT}/udp (TURNS TLS/DTLS)"
echo "  - ${TURN_MIN_PORT}-${TURN_MAX_PORT}/udp (WebRTC media relay)"
