# 002 – Persistenza delle richieste

- **Modulo:** nucleo comune
- **Data:** 2026-12-27
- **Stato:** accettata

## Contesto

Le richieste stavano in memoria e si perdevano al riavvio. La #2 chiede di salvarle su PostgreSQL con
migrazioni Flyway, e lo scheduler (#13) deve poter riprendere dopo un riavvio quelle rimaste a metà.
È un PoC: serve lo schema più semplice che lo dimostri.

## Alternative valutate

**Accesso ai dati**

| Opzione | Pro | Contro |
| --- | --- | --- |
| `JdbcClient` (`spring-boot-starter-jdbc`) | SQL visibile, nessuna classe in più da mappare | le query si scrivono a mano |
| Spring Data JDBC | salva la richiesta con una chiamata | a ogni salvataggio cancella e riscrive le righe collegate; richiede accorgimenti per gli ID assegnati da noi |
| JPA / Hibernate | il più diffuso | non gestisce i record come entità; troppo per tre tabelle |

**Due modifiche contemporanee alla stessa richiesta**

- *Numero di versione:* la seconda modifica viene rifiutata. Se è `markForwarded`, l'ordine è già
  partito ma non risulta inviato, e verrebbe rimandato.
- *Blocco della riga (`SELECT ... FOR UPDATE`):* la seconda aspetta la prima e legge i dati aggiornati.

**JSON prodotti dai moduli**

- *`jsonb`:* si può interrogare, ma riordina i campi.
- *`text`:* restituisce esattamente ciò che è stato salvato. Il core non legge questi JSON.

**Risultato della Validazione**

- *Tabella separata:* serve se una richiesta ha più esiti. La prima versione del core ne prevedeva fino a tre.
- *Colonne di `requests`:* bastano se l'esito è uno solo, come chiede R34-F-O (una sola intenzione
  principale per messaggio).

## Decisione

`JdbcClient`, blocco della riga, JSON in colonne `text` ed esito dentro `requests`, con tre tabelle:

```mermaid
erDiagram
    requests ||--o{ attachments : "ha"
    requests ||--|{ request_logs : "registra"

    requests {
        uuid id PK
        text channel UK "unico con external_message_id"
        text external_message_id UK
        text sender
        text customer_id "facoltativo"
        timestamptz received_at
        text content
        text status
        text failure_reason "facoltativo"
        text extracted_text "facoltativo"
        text interpretation_json "facoltativo"
        text outcome_type "vuoto finché non c'è un esito"
        text outcome_json "facoltativo"
        text outcome_errors "lista JSON"
        text outcome_warnings "lista JSON"
        int forwarding_attempts
    }
    attachments {
        uuid request_id PK, FK
        int position PK
        text file_name "facoltativo"
        text content_type "facoltativo"
        text path
    }
    request_logs {
        bigint id PK
        uuid request_id FK
        timestamptz at
        text from_status "facoltativo"
        text to_status
        text detail "facoltativo"
    }
```

- **Duplicati:** li scarta il vincolo di unicità su canale e ID del messaggio, con
  `INSERT ... ON CONFLICT DO NOTHING`.
- **Allegati:** i file restano su disco. In un'unica transazione si inserisce la richiesta, si scrivono
  i file e si inseriscono le righe: se un file non si salva, la richiesta non risulta registrata. Al
  massimo resta un file senza richiesta.
- **Stati:** sono testo semplice. I passaggi ammessi restano solo in `RequestStatus`, per non scrivere
  le stesse regole due volte.
- **Errori e avvisi dell'esito:** una lista JSON per colonna, perché si leggono sempre insieme al
  resto.
- **Motivo dell'errore:** `failure_reason` vale per lo stato attuale e si svuota con un nuovo tentativo; lo
  storico lo conserva.
- **Richieste ferme (#13):** si trovano dall'ultima riga di `request_logs`, senza altre colonne.
- **Eventi:** si pubblicano nella transazione e, con `@TransactionalEventListener`, arrivano ai moduli
  solo a salvataggio concluso.

**Cosa cambia per il gruppo:** per avviare il backend serve il PostgreSQL di Docker Compose, e i test
che avviano Spring (`*IT.java`) richiedono Docker.

**Rimandati all'MVP:** cifratura dei dati e degli allegati (R59-F-O), paginazione, indici aggiuntivi,
cancellazione delle richieste vecchie.

## Evidenze

- Tabelle in `backend/src/main/resources/db/migration/V1__create_request_tables.sql`, codice in
  `RequestRepository` e `RequestServiceImpl`.
- Test su PostgreSQL 16 in `RequestServiceImplIT` e `RequestEventsIT`, eseguiti da `./mvnw verify`.
  Togliendo `FOR UPDATE` o la pulizia del carattere nullo i test falliscono.

Le prove sulle scelte, fatte prima con `psql` e poi riprese in gran parte nei test:

| Prova | Esito |
| --- | --- |
| Stesso messaggio due volte, anche in contemporanea | una sola riga |
| Stesso ID su un altro canale | accettato |
| Registrazione annullata a metà | il messaggio si può registrare di nuovo |
| Due modifiche insieme alla stessa richiesta | la seconda aspetta e legge lo stato aggiornato |
| Riavvio del database | i dati restano e le richieste ferme si ritrovano |
| JSON salvato come `jsonb` | campi riordinati; con `text` resta identico |
| Testo con il carattere nullo (`\u0000`) | rifiutato da PostgreSQL: il core lo toglie, perché può comparire nel testo estratto da un PDF |
