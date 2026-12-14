#!/usr/bin/env bash
# Blocca (exit 1) se tra i file tracciati da Git compaiono segreti o configurazioni private.
# Usabile a mano prima di un push, come hook pre-commit e nella CI.
set -euo pipefail

echo "[SECURITY CHECK] Scansione anti-segreti sui file tracciati da Git..."

# 1. Controllo sui NOMI dei file tracciati
FORBIDDEN_FILES=$(git ls-files | grep -v 'verify_no_secrets.sh' \
  | grep -E '(application-local\.|\.env$|_secret|\.pem$|\.key$)' || true)
if [[ -n "$FORBIDDEN_FILES" ]]; then
  echo "[ERRORE CRITICO] Trovati file di configurazione privata tracciati in Git:" >&2
  echo "$FORBIDDEN_FILES" >&2
  echo "Rimuovili dall'indice con: git rm --cached <file>" >&2
  exit 1
fi

# 2. Controllo sul CONTENUTO dei file testuali tracciati
SECRET_MATCHES=$(git ls-files | grep -v 'verify_no_secrets.sh' | xargs -r grep -n -I -E \
  "(BEGIN (RSA|OPENSSH|EC) PRIVATE KEY|password[[:space:]]*=[[:space:]]*[\"'][^\"']+)" 2>/dev/null || true)
if [[ -n "$SECRET_MATCHES" ]]; then
  echo "[ERRORE CRITICO] Rilevate potenziali credenziali hardcoded nei file tracciati:" >&2
  echo "$SECRET_MATCHES" >&2
  exit 1
fi

echo "[OK] Nessun segreto rilevato nei file tracciati."
exit 0
