#!/usr/bin/env bash
# Prova il flusso completo (interpretazione e validazione) su uno o più modelli di Ollama, uno alla
# volta, e aggiunge le misure a data/metriche/esecuzioni.csv e riepilogo.csv.
#
#   scripts/prova-modelli.sh                          tutti i modelli installati
#   scripts/prova-modelli.sh qwen2.5:7b-instruct-q8_0 solo quelli indicati
#
# Variabili facoltative: MESSAGGI (file dei messaggi), RIPETIZIONI, RICHIESTE_INSIEME, PROVA (nome
# della prova), CARTELLA (dove salvare). Valgono anche quelle di application.yml, per esempio
# AI_MAX_CONCURRENT_CALLS.
set -euo pipefail
cd "$(dirname "$0")/.."

if (($#)); then modelli=("$@"); else mapfile -t modelli < <(ollama list | awk 'NR > 1 { print $1 }'); fi
((${#modelli[@]})) || { echo "Nessun modello installato" >&2; exit 1; }

hardware=$(nvidia-smi --query-gpu=name,memory.total --format=csv,noheader 2>/dev/null | head -1) \
  || hardware="solo CPU, $(nproc) core"
versione=$(git describe --always --dirty)

(cd backend && ./mvnw -q compile dependency:build-classpath -Dmdep.outputFile=target/classpath.txt)
classi="backend/target/classes:$(<backend/target/classpath.txt)"

falliti=0
for modello in "${modelli[@]}"; do
  # Si parte sempre senza modelli in memoria: il caricamento si misura e la GPU non è condivisa
  ollama ps | awk 'NR > 1 { print $1 }' | xargs -r -n 1 ollama stop
  echo "=== $modello"
  java -cp "$classi" io.app.demo.ModelTrial \
    --app.ai.model-name="$modello" --hardware="$hardware" --versione="$versione" \
    --messaggi="${MESSAGGI:-samples/interpretazione/flusso.json}" \
    --cartella="${CARTELLA:-data/metriche}" --prova="${PROVA:-flusso}" \
    --ripetizioni="${RIPETIZIONI:-3}" --richieste-insieme="${RICHIESTE_INSIEME:-1}" \
    || { echo "Prova non riuscita: $modello" >&2; falliti=$((falliti + 1)); }
done
exit $((falliti > 0))
