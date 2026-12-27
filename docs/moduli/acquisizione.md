# Acquisizione

Ricezione dei dati in ingresso dai canali previsti (e-mail con allegati e messaggi vocali WhatsApp),
scarto dei duplicati, identificazione del cliente tramite anagrafica e registrazione delle richieste
nel nucleo comune (`io.app.core`) con stato `RECEIVED`.

- **Package:** `io.app.ingestion` (in `backend/src/main/java/io/app/ingestion/`)
- **Decisioni tecnologiche:** [001 – Protocollo e libreria per la lettura della casella e-mail](../decisioni/001-lettura-casella-email.md)

## Domanda da verificare

- **Canale E-mail con allegati (#3):** il sistema riesce a leggere automaticamente le e-mail con un
  ordine in PDF allegato da una casella di posta, scartare i duplicati tramite `Message-ID`,
  associare il cliente tramite anagrafica e registrarle nel nucleo comune (`io.app.core`) in stato
  `RECEIVED` pubblicando l'evento `RequestReceived`?
- **Canale WhatsApp vocali (#8):** _in corso (issue #8)._

## Tecnologia scelta

- **Canale E-mail (#3):**
  - **Jakarta Mail 2.1 / Eclipse Angus Mail** tramite `spring-boot-starter-mail`, con protocollo
    selezionabile da configurazione (`imap`/`imaps` verso l'MVP e nei test `TI-1`, `pop3` sulla porta
    `1110` contro `app-mailpit` in locale);
  - **Polling periodico** con `@Scheduled` di Spring (`EmailPollingScheduler`, ritardo fisso
    configurabile via `app.ingestion.mail.poll-interval`, disattivabile con `app.ingestion.mail.enabled`);
  - **Risoluzione anagrafica** tramite `RestClient` verso `GET /api/v1/anagrafica/contatti?email=...`
    (simulato in locale da WireMock), con `customerId = null` se il mittente non è censito;
  - **Test automatici:** JUnit 5, Mockito, AssertJ, `WireMock` e **`GreenMail`** (`greenmail-junit5`,
    server SMTP/IMAP/POP3 in-memory).
- **Canale WhatsApp (#8):** _da completare nella issue #8._

## Architettura e flusso (Canale E-mail #3)

```mermaid
flowchart TD
    SCH["EmailPollingScheduler (@Scheduled)"] --> SVC["EmailIngestionService"]
    SVC --> CLI["JakartaEmailMailboxClient (IMAP/POP3)"]
    CLI -->|errore accesso| ERR["Log errore e ripresa al ciclo successivo (R7-F-O)"]
    CLI --> PAR["MimeEmailParser"]
    PAR --> DUP{"Message-ID già acquisito?"}
    DUP -->|sì| SKIP["Scartato e loggato, nessun evento (R14-F-O)"]
    DUP -->|no| DIR["HttpCustomerDirectoryClient (WireMock anagrafica)"]
    DIR --> MAP["EmailRequestMapper (subject + body in content)"]
    MAP --> REG["RequestService.register(NewRequest)"]
    REG -->|duplicato nel core| SKIP
    REG -->|allegati validi| OK["Stato RECEIVED + evento RequestReceived"]
    REG -->|allegato non supportato o illeggibile| KO["RequestService.markFailed -> stato FAILED (R3-F-O)"]
```

### Componenti principali (`io.app.ingestion`)

Tutte le classi specifiche del canale e-mail sono prefissate (`Email*`, `Mime*`, `Jakarta*`) per
convivere senza conflitti con il futuro canale WhatsApp (#8) nello stesso package.

| Classe | Ruolo |
|---|---|
| `EmailPollingScheduler` | Esegue il polling periodico a ritardo fisso; risolve `RequestService` via `ObjectProvider` senza bloccare l'avvio finché `#2` non fornisce il bean DB. |
| `JakartaEmailMailboxClient` | Gestisce connessione IMAP/IMAPS (`FlagTerm` sui non letti + marcatura `SEEN`) e POP3/POP3S (`READ_ONLY`, compatibile con Mailpit locale), isolando eventuali singoli messaggi malformati senza bloccare i successivi. |
| `MimeEmailParser` | Estrae mittente, `Message-ID` (con fallback SHA-256 deterministico se assente), oggetto, testo (`text/plain` o fallback HTML) e valida formato/dimensione degli allegati. |
| `HttpCustomerDirectoryClient` | Implementa `CustomerDirectoryClient` interrogando `GET /api/v1/anagrafica/contatti?email=...` (riusabile ed estendibile anche dal canale WhatsApp `#8`). |
| `EmailRequestMapper` | Converte `IncomingEmail` in `io.app.core.NewRequest` e isola la composizione temporanea di `subject` + `bodyText` dentro `content`. |
| `EmailIngestionService` | Coordina polling resiliente (`R7-F-O`), scarto duplicati (`R14-F-O`), salvataggio nel core (`R1-F-O`/`R2-F-O`) e marcatura `FAILED` su allegati invalidi (`R3-F-O`). |
| `EmailIngestionProperties` / `CustomerDirectoryProperties` | Configurazione tipizzata e validata da `application.yml`. |

### Parametri di configurazione (`application.yml`)

| Proprietà | Variabile d'ambiente | Default locale | Uso |
|---|---|---|---|
| `app.ingestion.mail.enabled` | `MAIL_INGESTION_ENABLED` | `true` | Attiva/disattiva lo scheduler e-mail |
| `app.ingestion.mail.protocol` | `MAIL_PROTOCOL` | `pop3` | Protocollo (`pop3`, `pop3s`, `imap`, `imaps`) |
| `app.ingestion.mail.host` / `port` | `MAIL_HOST` / `MAIL_PORT` | `localhost` / `1110` | Server casella (Mailpit POP3 in locale) |
| `app.ingestion.mail.username` / `password` | `MAIL_USER` / `MAIL_PASS` | `aira` / `aira_dev_mail` | Credenziali casella locale (allineate a `MP_POP3_AUTH`) |
| `app.ingestion.mail.poll-interval` | `MAIL_POLL_INTERVAL` | `PT5S` | Intervallo ISO-8601 tra due cicli di lettura |
| `app.ingestion.mail.allowed-content-types` | `MAIL_ALLOWED_CONTENT_TYPES` | `application/pdf` | Formati MIME ammessi (estendibile con immagini) |
| `app.ingestion.anagrafica.base-url` | `ANAGRAFICA_BASE_URL` | `http://localhost:8089` | Endpoint servizio anagrafica (WireMock) |

## Come eseguirlo

### 1. Test automatici (unità + integrazione)

Dalla cartella `backend/`:

```bash
./mvnw verify
```

I test nel package `io.app.ingestion` verificano:

- **`EmailIngestionServiceTest`** (`TU-8`, `TU-9`, `TU-10`, `TU-11`): acquisizione con allegato PDF
  in stato `RECEIVED` e risoluzione cliente, scarto duplicati (in sessione e nel core) con log,
  marcatura `FAILED` su allegati non supportati o illeggibili, resilienza e ripresa dopo errore di
  accesso alla casella;
- **`JakartaEmailMailboxClientTest`**: gestione per singolo messaggio degli errori MIME (`AddressException` su intestazione `From` malformata senza bloccare i messaggi successivi), propagazione di `FolderClosedException` come `MailboxAccessException` e fallback IMAP `READ_ONLY`;
- **`MimeEmailParserTest`**: parsing `multipart/mixed`, `multipart/alternative`, fallback HTML,
  inferenza `application/pdf` da `application/octet-stream`, controlli su formato/dimensione/vuoto
  e `Message-ID` sintetico di fallback;
- **`HttpCustomerDirectoryClientTest`**: interrogazione dell'anagrafica su WireMock (attivo,
  disattivo, 404, errore server);
- **`EmailIngestionIT`** (`TI-1`): invio reale via SMTP di un'e-mail sintetica con
  `samples/synthetic/ordine_sintetico_001.pdf` allegato, lettura automatica su **IMAP** e verifica
  su **POP3** con GreenMail, risoluzione anagrafica WireMock, verifica stato `RECEIVED`, evento
  `RequestReceived`, assenza di duplicati e gestione allegati non supportati (`FAILED`).

### 2. Prova manuale dal vivo (Docker Compose + Mailpit + WireMock)

Per provare il flusso completo con mano in locale (funziona sia su **Ubuntu 24.04 / WSL2** sia su macOS):

```bash
# Terminale 1 — Avviare Mailpit (SMTP 1025, POP3 1110, Web UI 8025) e WireMock (8089)
cd infrastructure && docker compose up -d app-mailpit app-wiremock

# Avviare il backend in modalità demo locale: usa TestPocApplication (src/test/java),
# che fornisce uno stub in-memory di RequestService + GET /api/demo/requests finché #2 non
# include il database; quando #2 sarà completo basterà ./mvnw spring-boot:run
cd ../backend && ./mvnw spring-boot:test-run
```

In un secondo terminale, dalla radice del repository `PoC`, inviare un'e-mail sintetica con il PDF
d'ordine allegato (`samples/synthetic/ordine_sintetico_001.pdf`):

```bash
# Prova A: ordine PDF valido da cliente censito in anagrafica (CLI-001)
python3 - <<'PY'
import smtplib
from email.message import EmailMessage
from pathlib import Path

msg = EmailMessage()
msg["From"] = "ordini@cliente-c001.example.com"
msg["To"] = "acquisizione@azienda.example.com"
msg["Subject"] = "Ordine urgente reparto assemblaggio"
msg["Message-ID"] = "<demo-ordine-001@cliente-c001.example.com>"
msg.set_content("Buongiorno, in allegato trovate l'ordine PDF.")
pdf = Path("samples/synthetic/ordine_sintetico_001.pdf").read_bytes()
msg.add_attachment(pdf, maintype="application", subtype="pdf", filename="ordine_sintetico_001.pdf")

with smtplib.SMTP("localhost", 1025) as s:
    s.send_message(msg)
PY
```

Entro 5 secondi verificare:

- **Casella Mailpit (Web UI):** aprire `http://localhost:8025` per vedere l'e-mail recapitata;
- **Richieste acquisite dal backend:** eseguire `curl -s http://localhost:8080/api/demo/requests | jq`
  (deve comparire la richiesta con `"status": "RECEIVED"`, `"customerId": "CLI-001"` e l'allegato
  salvato in `data/incoming_raw/`);
- **Scarto duplicati (`TU-9`):** rilanciando lo stesso snippet (stesso `Message-ID`) o attendendo i
  cicli POP3 successivi, il numero di richieste su `/api/demo/requests` resta invariato;
- **Allegato non supportato (`TU-10` / `R3-F-O`):** inviando un file `.zip` (es. sostituendo
  `maintype="application", subtype="zip", filename="ordine.zip"` con un nuovo `Message-ID`), la
  richiesta viene registrata con `"status": "FAILED"` e il motivo nel campo `failureReason`.

Al termine della prova fermare il backend (`Ctrl+C`) e spegnere i container:

```bash
cd infrastructure && docker compose down
```

## Punti aperti e contratto con gli altri moduli

- **Oggetto dell'e-mail (`TODO(ingestion-subject)`):** finché `io.app.core.NewRequest` non prevede
  un campo `subject` dedicato, `EmailRequestMapper.composeContent` inserisce l'oggetto in testa a
  `Request.content()` nel formato `"Oggetto: <subject>\n\n<bodyText>"` (mantenendo però `subject` e
  `bodyText` già separati nel modello interno `IncomingEmail` per rendere banale il futuro refactoring).
- **Connessione con il Core (#2):** `EmailPollingScheduler` usa `ObjectProvider<RequestService>`;
  appena `#2` fornirà l'implementazione PostgreSQL di `RequestService`, il polling si attiverà
  automaticamente anche con `./mvnw spring-boot:run` senza modifiche in `io.app.ingestion`.
- **Riuso per WhatsApp (#8):** `CustomerDirectoryClient` è già separato dal canale e-mail e può
  essere esteso (es. `findCustomerIdByPhone`) per risolvere `customerId` anche dai messaggi WhatsApp.

## Esito

| Sotto-modulo / Canale | Issue | Stato | Note |
|---|---|---|---|
| E-mail con allegati PDF | #3 | ✅ Verificato | Coperti `TU-8`, `TU-9`, `TU-10`, `TU-11` e `TI-1` (IMAP e POP3); verificato su macOS e Ubuntu 24.04 LTS |
| Messaggi vocali WhatsApp | #8 | ⏳ In corso | Da verificare nella issue dedicata |
