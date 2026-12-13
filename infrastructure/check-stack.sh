#!/usr/bin/env bash
# Verifica che tutti i servizi locali siano attivi, nell'ordine di avvio previsto.
set -euo pipefail

echo "[1/4] Verifica PostgreSQL..."
docker exec app-postgres pg_isready -U "${DB_USER:-app_user}" -d "${DB_NAME:-app_db}" >/dev/null
echo " -> OK: PostgreSQL pronto."

echo "[2/4] Verifica Mailpit..."
curl -sf http://localhost:8025/api/v1/info >/dev/null
echo " -> OK: Mailpit pronto."

echo "[3/4] Verifica WireMock..."
curl -sf http://localhost:8089/__admin/mappings >/dev/null
echo " -> OK: WireMock pronto."

echo "[4/4] Verifica Ollama..."
curl -sf http://localhost:11434/api/tags >/dev/null
echo " -> OK: Ollama pronto."

echo "TUTTI I SERVIZI INFRASTRUTTURALI SONO OPERATIVI."
