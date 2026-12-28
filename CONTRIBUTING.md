# Come contribuire

Regole di lavoro sul repository del PoC. Valgono per tutti i membri del gruppo.

## Ambiente di sviluppo

Ambiente comune del gruppo:

| Componente | Versione |
|---|---|
| Sistema | WSL2 con Ubuntu 24.04 LTS |
| Java | OpenJDK 21 LTS |
| Build | Maven (tramite il wrapper `./mvnw`, che scarica da solo la versione corretta) |
| Framework | Spring Boot 3.3 |
| Node.js | 22 LTS (per il frontend Angular) |
| Container | Docker Engine con Docker Compose v2 |
| LLM locale | Ollama con `qwen2.5:7b-instruct` |
| IDE | IntelliJ IDEA (backend), WebStorm (frontend), DBeaver, Postman |

Il repository va clonato **nel filesystem Linux di WSL2** (es. `~/app-workspace/PoC`), non in
`/mnt/c/...`: le compilazioni sono molto più veloci. Gli IDE su Windows aprono il progetto da
`\\wsl.localhost\Ubuntu-24.04\home\<utente>\app-workspace\PoC`.

```bash
git clone git@github.com:Team-13oolean/PoC.git ~/app-workspace/PoC
```

## Flusso di lavoro

Nessuno lavora direttamente su `main`: il branch è protetto e accetta modifiche solo tramite
Pull Request.

1. **Issue.** Ogni attività parte da una issue su GitHub, creata con uno dei modelli
   (*Verifica tecnologica* o *Segnalazione bug*) e assegnata a chi la svolge.
2. **Allineamento.** Prima di iniziare, aggiornare `main`:
   ```bash
   git switch main
   git pull --rebase origin main
   ```
3. **Branch.** Creare un branch con il numero della issue:
   ```bash
   git switch -c feature/14-estrazione-pdf
   ```
   | Prefisso | Quando |
   |---|---|
   | `feature/<n>-<descrizione>` | nuova funzionalità o verifica |
   | `fix/<n>-<descrizione>` | correzione di un bug |
   | `chore/<n>-<descrizione>` | configurazione, CI, dipendenze, documentazione |
4. **Commit.** Commit piccoli e frequenti, con messaggi nel formato descritto sotto.
5. **Push e Pull Request.** `git push -u origin <branch>`, poi aprire la PR verso `main`
   compilando il modello e scrivendo `Closes #<n>`.
6. **Verifica.** Il merge è possibile solo se:
   - la CI è verde (controlli di sicurezza, build e test);
   - il Verificatore ha approvato la PR.

   Se il Verificatore chiede modifiche, l'autore le committa sullo stesso branch e richiede
   una nuova revisione.
7. **Merge.** Si usa sempre **Squash and merge**: tutti i commit della PR diventano un solo
   commit su `main`, con il titolo della PR come messaggio. Il branch viene cancellato in
   automatico e la issue si chiude.

Se `git push` viene rifiutato perché `main` è avanzato, riallinearsi con
`git pull --rebase origin main`. Mai usare `git push --force` su `main`.

## Messaggi di commit e titoli delle PR

Formato [Conventional Commits](https://www.conventionalcommits.org/):

```
<tipo>(<ambito>): <descrizione al presente, minuscola>
```

| Tipo | Uso |
|---|---|
| `feat` | nuova funzionalità |
| `fix` | correzione di un bug |
| `test` | aggiunta o modifica di test |
| `refactor` | modifica del codice senza cambiare il comportamento |
| `docs` | documentazione |
| `chore` | configurazione, dipendenze, CI |

Ambiti: `core`, `ingestion`, `extraction`, `interpretation`, `integration`, `infra`, `ci`.

Esempi: `feat(extraction): estrazione del testo da PDF con PDFBox`,
`fix(integration): gestione del timeout verso il servizio B2B (fixes #21)`.

## Convenzioni per il codice

- Tutto il codice Java sta sotto il package `io.app`; ogni modulo ha il proprio sotto-package:

  | Modulo | Package |
  |---|---|
  | Nucleo comune | `io.app.core` |
  | Acquisizione | `io.app.ingestion` |
  | Estrazione | `io.app.extraction` |
  | Interpretazione (LLM) | `io.app.interpretation` |
  | Integrazione B2B | `io.app.integration` |

  Un modulo non dipende dall'implementazione interna di un altro: comunicano tramite
  interfacce e DTO.
- Formattazione secondo `.editorconfig` (UTF-8, fine riga LF, 4 spazi in Java).
- Nomi di classi, metodi e variabili in inglese; commenti e documentazione in italiano.
- Ogni verifica è accompagnata da test (JUnit 5, Mockito, AssertJ) in
  `backend/src/test/java/io/app/<modulo>/`.
- La configurazione si legge da `application.yml` tramite variabili d'ambiente
  (`${VARIABILE:default}`): niente valori sensibili nel codice.

## Test e copertura del codice

I test del backend sono suddivisi per tipologia tramite convenzione sul nome del file e tag JUnit 5:

| Tipologia | Nome file / Tag | Strumenti | Esecuzione |
|---|---|---|---|
| Test di unità | `*Test.java`, `*Tests.java` | JUnit 5, Mockito, AssertJ | `./mvnw test` |
| Test di integrazione | `*IT.java` | Spring Boot Test, Testcontainers (PostgreSQL), WireMock | `./mvnw verify` |
| Test con LLM locale reale | `@Tag("local-llm")` | Ollama attivo in locale (`qwen2.5:7b-instruct`) | `./mvnw verify -Plocal-llm` |

- I test di integrazione richiedono Docker avviato: il PostgreSQL temporaneo parte da solo in ogni test
  che avvia Spring.
- I test marcati con `@Tag("local-llm")` sono esclusi di default da `./mvnw test`, `./mvnw verify`
  e dalla pipeline CI, perché richiedono Ollama con il modello caricato sulla macchina locale.
- La copertura del codice è misurata automaticamente con **JaCoCo** durante `./mvnw test` (sola
  copertura unitaria) e `./mvnw verify` (copertura combinata unità + integrazione):
  - report HTML locale in `backend/target/site/jacoco/index.html` (oltre a `jacoco.xml` e `jacoco.csv`);
  - le soglie minime bloccanti sono configurabili in `backend/pom.xml` tramite le proprietà
    `jacoco.line.minimum` e `jacoco.branch.minimum` (impostate inizialmente a `0.00` e sovrascrivibili
    da terminale, ad esempio `./mvnw verify -Djacoco.line.minimum=0.70`);
  - nella CI di GitHub Actions il riepilogo compare nel *Summary* del job e il report HTML completo è
    scaricabile dagli *Artifacts* della run (`backend-test-coverage-report`).

## Segreti e dati

- Mai committare credenziali, chiavi API o dati reali di clienti.
- Le configurazioni locali vanno in file ignorati da Git: `backend/application-local.yml`
  (da `backend/application.example.yml`) e `infrastructure/.env` (da `infrastructure/.env.example`).
- I dati di prova vanno in `samples/synthetic/` e devono essere inventati (domini `.example.com`).
- Prima di un push si può eseguire lo stesso controllo della CI:
  ```bash
  bash scripts/verify_no_secrets.sh
  ```

## Comandi utili

```bash
# Avviare i servizi di supporto (PostgreSQL, Mailpit, WireMock) e verificarli
cd infrastructure && docker compose up -d && ./check-stack.sh

# Eseguire i soli test di unità e generare il report JaCoCo locale
cd backend && ./mvnw test

# Compilare, eseguire test di unità e di integrazione e verificare la copertura (lo stesso comando della CI)
cd backend && ./mvnw verify

# Eseguire anche i test con LLM locale reale (@Tag("local-llm"), richiede Ollama attivo)
cd backend && ./mvnw verify -Plocal-llm

# Verificare il rispetto di una soglia minima personalizzata di copertura righe (es. 70%)
cd backend && ./mvnw verify -Djacoco.line.minimum=0.70

# Avviare il backend
cd backend && ./mvnw spring-boot:run
```
