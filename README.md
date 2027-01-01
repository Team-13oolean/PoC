# Proof of Concept – 13oolean

[![CI](https://github.com/Team-13oolean/PoC/actions/workflows/ci.yml/badge.svg)](https://github.com/Team-13oolean/PoC/actions/workflows/ci.yml)

Proof of Concept realizzato dal gruppo **13oolean** per il progetto didattico
del corso di Ingegneria del Software (Università degli Studi di Padova, A.A. 2026/2027).

> [!WARNING]
> Questo repository ha il solo scopo di verificare la validità delle scelte
> tecnologiche. Il codice **non verrà riutilizzato** nel MVP e il repository
> verrà archiviato dopo la revisione RTB.

## Obiettivi

Il PoC verifica la fattibilità di ciascun modulo del sistema:

| Modulo | Package | Cosa verifichiamo | Esito |
|---|---|---|---|
| [Acquisizione](docs/moduli/acquisizione.md) | `io.app.ingestion` | Lettura automatica e-mail con PDF (IMAP/POP3) e vocali WhatsApp, scarto duplicati | ⏳ |
| [Estrazione](docs/moduli/estrazione.md) | `io.app.extraction` | Da definire | ⏳ |
| [Interpretazione (LLM)](docs/moduli/interpretazione.md) | `io.app.interpretation` | Da definire | ⏳ |
| [Integrazione B2B](docs/moduli/integrazione-b2b.md) | `io.app.integration` | Da definire | ⏳ |
| [Nucleo comune](docs/moduli/nucleo-comune.md) | `io.app.core` | Stati, eventi e salvataggio delle richieste su PostgreSQL | ⏳ |

Legenda esito: ⏳ in corso · ✅ verificato · ❌ scartato

## Stack tecnologico

Java 21 · Spring Boot 3.3 · Maven · PostgreSQL 16 · Ollama (`qwen2.5:7b-instruct`) ·
Docker Compose (PostgreSQL, Mailpit, WireMock) · JUnit 5 / Mockito · GitHub Actions.
Ambiente di sviluppo: WSL2 con Ubuntu 24.04 LTS (dettagli in [CONTRIBUTING.md](CONTRIBUTING.md)).

## Struttura del repository

```
├── backend/          Applicazione Spring Boot (package io.app, un sotto-package per modulo)
├── infrastructure/   Servizi di supporto in Docker Compose e mapping WireMock
├── samples/          Dati sintetici per test e prove
├── data/             Cartella locale per gli allegati grezzi (contenuto ignorato da Git)
├── scripts/          Script di controllo (anti-segreti)
├── docs/             Schede dei moduli, decisioni tecnologiche, registro dei bug
└── .github/          Pipeline CI e modelli per issue e Pull Request
```

## Avvio

Prerequisiti: ambiente descritto in [CONTRIBUTING.md](CONTRIBUTING.md).

```bash
# 1. Servizi di supporto: attendere lo stato "healthy"
cd infrastructure
docker compose up -d
docker compose ps

# 2. Ollama con il modello locale
ollama pull qwen2.5:7b-instruct

# 3. Backend su http://localhost:8080
cd ../backend
./mvnw spring-boot:run
```

Per compilare ed eseguire i test: `cd backend && ./mvnw verify` (serve Docker avviato).

## Come contribuire

Branch, Pull Request, convenzioni di commit e di codice sono descritti in
[CONTRIBUTING.md](CONTRIBUTING.md).

## Documentazione

- Esiti del PoC: [`docs/`](docs/)
- Documentazione di progetto: repository [Documentazione](https://github.com/Team-13oolean/Documentazione)

## Team

- Andrea Guerra
- Davide Menegaldo
- Francesco Cirigliano
- Gabriele Maria D'Amico
- Giacomo Lazzarotto
- Michele Tosato
