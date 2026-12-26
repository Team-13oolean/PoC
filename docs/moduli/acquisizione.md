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
  - **Polling periodico** con `@Scheduled` di Spring (`EmailPollingScheduler`, ritardo fisso configurabile
    via `app.ingestion.mail.poll-interval`, disattivabile con `app.ingestion.mail.enabled`);
  - **Risoluzione anagrafica** tramite `RestClient` verso `GET /api/v1/anagrafica/contatti?email=...`
    (simulato in locale da WireMock), con `customerId = null` se il mittente non è censito;
  - **Test automatici:** JUnit 5, Mockito, AssertJ, `WireMock` e **`GreenMail`** (`greenmail-junit5`,
    server SMTP/IMAP/POP3 in-memory).
  - *Nota progettuale:* l'oggetto dell'e-mail (`subject`) è mantenuto separato nel modello interno
    `IncomingEmail` e concatenato temporaneamente in `NewRequest.content` dentro
    `EmailRequestMapper.composeContent` (segnalato da un `TODO` esplicito) in attesa di un eventuale
    campo dedicato nel contratto `io.app.core`.
- **Canale WhatsApp (#8):** _da completare nella issue #8._

## Come eseguirlo

### Test automatici (unità + integrazione)

Eseguire dalla cartella `backend/`:

```bash
./mvnw verify
```

I test nel package `io.app.ingestion` verificano:

- **`EmailIngestionServiceTest`** (`TU-8`, `TU-9`, `TU-10`, `TU-11`): acquisizione con allegato PDF
  in stato `RECEIVED` e risoluzione cliente, scarto duplicati (in sessione e nel core) con log,
  marcatura `FAILED` su allegati non supportati o illeggibili, resilienza e ripresa dopo errore di
  accesso alla casella;
- **`MimeEmailParserTest`**: parsing `multipart/mixed`, `multipart/alternative`, fallback HTML,
  inferenza `application/pdf` da `application/octet-stream`, controlli su formato/dimensione/vuoto
  e `Message-ID` sintetico di fallback;
- **`HttpCustomerDirectoryClientTest`**: interrogazione dell'anagrafica su WireMock (attivo,
  disattivo, 404, errore server);
- **`EmailIngestionIT`** (`TI-1`): invio reale via SMTP di un'e-mail sintetica con
  `samples/synthetic/ordine_sintetico_001.pdf` allegato, lettura automatica su **IMAP** e verifica
  su **POP3** con GreenMail, risoluzione anagrafica WireMock, verifica stato `RECEIVED`, evento
  `RequestReceived`, assenza di duplicati e gestione allegati non supportati (`FAILED`).

### Prova manuale in ambiente locale (Docker Compose + Mailpit)

```bash
# 1. Avviare Mailpit (SMTP 1025, POP3 1110, Web UI 8025) e WireMock (8089)
cd infrastructure && docker compose up -d app-mailpit app-wiremock

# 2. Avviare il backend in modalità demo locale (stub in-memory del core + endpoint /api/demo/requests,
#    usabile finché non è disponibile l'implementazione DB di #2; poi basterà ./mvnw spring-boot:run)
cd ../backend && ./mvnw spring-boot:test-run
```

Inviando un'e-mail sintetica con un PDF allegato al server SMTP locale `localhost:1025` (da
`ordini@cliente-c001.example.com`), il messaggio compare nella Web UI di Mailpit
(`http://localhost:8025`), viene letto automaticamente dal poller via POP3 (`localhost:1110`) senza
duplicati ai cicli successivi, salva l'allegato in `data/incoming_raw/` ed è consultabile su
`http://localhost:8080/api/demo/requests`.

## Esito

| Sotto-modulo / Canale | Issue | Stato | Note |
|---|---|---|---|
| E-mail con allegati PDF | #3 | ✅ Verificato | Coperti `TU-8`, `TU-9`, `TU-10`, `TU-11` e `TI-1` (IMAP e POP3) |
| Messaggi vocali WhatsApp | #8 | ⏳ In corso | Da verificare nella issue dedicata |
