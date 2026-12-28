# Nucleo comune

Conserva le richieste, ne tiene lo stato e avvisa il modulo successivo. Gli altri moduli lo usano
solo tramite `RequestService` e non si chiamano mai tra loro.

- **Package:** `io.app.core` (in `backend/src/main/java/io/app/core/`)
- **A che punto è:** le richieste sono salvate su PostgreSQL e restano dopo un riavvio. Manca lo
  scheduler (#13) che riprende quelle rimaste a metà.
- **Scelte tecniche:** [002 – Persistenza delle richieste](../decisioni/002-persistenza-richieste.md).

## Stati di una richiesta

```mermaid
stateDiagram-v2
    [*] --> RECEIVED
    RECEIVED --> EXTRACTED
    EXTRACTED --> INTERPRETED
    INTERPRETED --> VALIDATED
    INTERPRETED --> NEEDS_REVIEW
    RECEIVED --> FAILED
    EXTRACTED --> FAILED
    INTERPRETED --> FAILED
    VALIDATED --> FORWARDED
    VALIDATED --> FORWARDING_FAILED
    FORWARDING_FAILED --> VALIDATED : nuovo tentativo
    FORWARDED --> [*]
    NEEDS_REVIEW --> [*]
    FAILED --> [*]
```

| Stato | Significato |
| --- | --- |
| `RECEIVED` | messaggio registrato, da leggere |
| `EXTRACTED` | testo estratto, da interpretare |
| `INTERPRETED` | contenuto capito, da controllare |
| `VALIDATED` | dati completi e corretti, pronti per l'inoltro |
| `NEEDS_REVIEW` | dati utili ma incompleti o dubbi: serve una persona |
| `FAILED` | nessun dato utile, oppure errore non recuperato |
| `FORWARDED` | inviata all'applicativo |
| `FORWARDING_FAILED` | dati corretti ma non consegnati: si può ritentare |

Si va solo in avanti, con un'eccezione: per ritentare un inoltro fallito si torna a `VALIDATED`.

## Flusso tra i moduli

```mermaid
flowchart TD
    M([E-mail o WhatsApp]) --> ACQ[Acquisizione]
    ACQ -->|register| DUP{Già registrato?}
    DUP -->|sì| SC([Scartato, nessun evento])
    DUP -->|no: RequestReceived| EST[Estrazione]
    EST -->|markFailed: file illeggibile| NR([FAILED])
    EST -->|markExtracted: RequestExtracted| INT[Interpretazione]
    INT -->|markFailed: testo vuoto o LLM in errore| NR
    INT -->|markInterpreted: RequestInterpreted| VAL[Validazione]
    VAL -->|markFailed: nessun dato utile| NR
    VAL -->|markNeedsReview: dati incompleti o dubbi| DV([NEEDS_REVIEW: serve una persona])
    VAL -->|markValidated: RequestValidated| B2B[Integrazione B2B]
    B2B -->|markForwarded| OK([FORWARDED])
    B2B -->|markForwardingFailed| KO[FORWARDING_FAILED]
    KO -.->|restano tentativi: retryForwarding, torna VALIDATED| B2B
    KO -->|tentativi esauriti| FERMA([Resta FORWARDING_FAILED: serve una persona])
```

Se il programma si blocca a metà, lo scheduler (#13) ripubblica l'evento dello stato in cui la
richiesta è rimasta e si ripete solo il passo interrotto.

## Un solo esito per richiesta

Di ogni messaggio si elabora **una sola intenzione principale**, quindi ogni richiesta ha un solo
`Outcome`. Lo chiede l'Analisi dei Requisiti:

| Requisito | Conseguenza |
| --- | --- |
| R31-F-O, R34-F-O | una sola intenzione, con priorità agli ordini; il resto si annota (`warnings` e log) |
| R40-F-O | se manca un dato non si inoltra nulla: un ordine non si divide in parte valida e parte dubbia |
| R43-F-Op | scomporre un messaggio in più richieste è opzionale, e creerebbe richieste separate, non più esiti |

| Campo di `Outcome` | Contenuto |
| --- | --- |
| `type` | `ORDER`, `SUPPORT` (assistenza) o `OTHER` |
| `json` | JSON finale; `null` per `OTHER` |
| `errors` | problemi trovati: campo, riga, codice, messaggio, valore letto |
| `warnings` | avvisi, per esempio le parti del messaggio non elaborate |

Un ordine con più articoli è un solo esito, con più righe nel JSON. L'esito non ha uno stato proprio:
vale quello della richiesta, scelto dal metodo che la Validazione chiama.

| Risultato della Validazione | Metodo |
| --- | --- |
| dati completi e corretti | `markValidated(id, outcome)`; senza JSON lancia un'eccezione |
| dati utili ma incompleti o dubbi, oppure `OTHER` | `markNeedsReview(id, outcome)` |
| nessun dato utile, cliente non riconosciuto, errore tecnico | `markFailed(id, motivo)` |

Il motivo di `markFailed` indica l'elemento che ha causato il problema (R56-F-O).

## Database

| Tabella | Contenuto |
| --- | --- |
| `requests` | una riga per richiesta, con stato attuale, esito e tentativi di inoltro |
| `attachments` | nome, tipo e percorso degli allegati: i file stanno su disco |
| `request_logs` | storico: una riga per ogni passaggio |

- **`RequestServiceImpl`** applica le regole e pubblica gli eventi. Ogni suo metodo è una transazione:
  si salva tutto o niente.
- **`RequestRepository`** contiene solo le query SQL. Gli altri moduli non la usano.
- **Modifiche contemporanee:** chi modifica una richiesta ne blocca la riga, la seconda modifica
  aspetta e trova i dati aggiornati.
- **Cambiare le tabelle:** si aggiunge un file `V2__descrizione.sql` in
  `backend/src/main/resources/db/migration/`. `V1` non si modifica più dopo il merge: Flyway
  bloccherebbe l'avvio di chi lo ha già eseguito.

Il backend si collega al PostgreSQL di `infrastructure/docker-compose.yml`. Per usarne un altro si
impostano `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER` e `DB_PASSWORD`: chi ha cambiato gli ultimi tre in
`infrastructure/.env` deve passarli anche al backend.

## Allegati

`register` salva i file in `data/incoming_raw/<ID richiesta>/` (ignorata da Git) con i nomi `1.pdf`,
`2.ogg`... Il nome originale resta in `Attachment.fileName()`, il file si legge da
`Attachment.path()`. Se un file non si salva, `register` lancia un'eccezione e il messaggio non
risulta registrato: l'Acquisizione lo segna come letto solo dopo `register`.

La cartella si cambia con `app.core.cartella-allegati` (variabile `ATTACHMENTS_DIR`). Il valore
predefinito vale avviando da `backend/`; da un'altra cartella va indicato un percorso assoluto.

## Tentativi di inoltro

Ogni richiesta conta i propri invii in `forwardingAttempts`. Il massimo, compreso il primo, è
`app.integrazioni.erp.max-tentativi-inoltro` (di default 3). Raggiunto il massimo resta
`FORWARDING_FAILED`: non diventa `FAILED`, perché i dati sono corretti e manca solo la consegna.

Per ritentare, lo scheduler (#13) chiama `retryForwarding(id, massimo)`: se restano tentativi la
richiesta torna `VALIDATED` e il core pubblica `RequestValidated`; altrimenti restituisce `false`.
`failureReason` contiene il motivo solo finché l'errore è in corso, poi resta nello storico. Il
rilancio manuale non fa parte del PoC.

## Cosa usa ogni modulo

| Modulo | Legge | Scrive |
| --- | --- | --- |
| Acquisizione | | `register(NewRequest)` |
| Estrazione | `find` | `markExtracted` o `markFailed` |
| Interpretazione | `find` | `markInterpreted` o `markFailed` |
| Validazione | `find` | `markValidated`, `markNeedsReview` o `markFailed` |
| Integrazione B2B | `find` | `markForwarded` o `markForwardingFailed` |
| Scheduler | `findAll` | `retryForwarding` |
| Monitoraggio | `findAll`, `history` | |

- **Chi ascolta un evento** usa sempre `@Async` insieme a `@TransactionalEventListener`, come nell'esempio
  in `package-info.java`. Senza `@Async` il modulo successivo non parte, e non compare nessun errore.
- **Acquisizione:** ricava l'ID del cliente dall'anagrafica (in locale simulata da WireMock) e lo
  passa in `customerId`; `null` se il mittente non è riconosciuto.
- **Estrazione:** il testo passato a `markExtracted` è già anonimizzato.
- **Interpretazione:** il formato di `interpretationJson` è libero, lo concordano Interpretazione e
  Validazione. L'ID del cliente non va inviato all'LLM. Se un messaggio contiene più cose si
  interpreta la principale, con priorità all'ordine.
- **Validazione:** costruisce i JSON finali, nel formato degli esempi in `samples/synthetic/`.

```java
// Ordine completo
requests.markValidated(requestId,
        new Outcome(OutcomeType.ORDER, orderJson, List.of(), List.of()));

// Ordine a cui manca una quantità: non si inoltra
requests.markNeedsReview(requestId,
        new Outcome(OutcomeType.ORDER, orderJson,
                List.of(new OutcomeError("quantita", 2, "MANCANTE", "Manca la quantità", null)),
                List.of()));
```

- **Integrazione B2B:** invia il JSON e ne segna il risultato.

```java
Request request = requests.find(event.requestId());
if (request.status() != RequestStatus.VALIDATED) {
    return;
}
try {
    send(request.outcome().json());
} catch (Exception e) {
    requests.markForwardingFailed(request.id(), e.getMessage());
    return;
}
requests.markForwarded(request.id());
```

## Punti aperti

- **Allegati:** sono salvati in chiaro, mentre l'Analisi dei Requisiti chiede di cifrarli (R59-F-O).
- **Anonimizzazione:** nessuna issue del PoC la copre. Il core riceve il testo già anonimizzato e
  non conserva la corrispondenza tra segnaposto e valori originali.
- **ID del cliente:** chi sviluppa l'Acquisizione (#3, #8) deve ricavarlo dall'anagrafica.
- **Dati mancanti:** R40-F-O dice «non riuscita», mentre l'incontro con l'azienda del 17/12/2026
  (DEC-1.4) chiede di segnalarli per una verifica manuale. Il core segue l'incontro con
  `NEEDS_REVIEW`; il requisito va allineato.
- **Messaggi `OTHER`:** per ora `NEEDS_REVIEW`, mentre R33-F-O dice «non riuscita» per le intenzioni non
  supportate. Il gruppo deve decidere.
- **Verifica manuale:** nel PoC `NEEDS_REVIEW` è uno stato finale. Correggere e riprendere una richiesta
  è opzionale (R93-F-Op, R96-F-Op).
- **Formato dell'ordine:** `samples/synthetic/ordine_sintetico_001.json` è cambiato (riguarda #6,
  #7 e #15).

## Come eseguirlo

```bash
# Avviare PostgreSQL e poi il backend, che crea le tabelle da solo
cd infrastructure && docker compose up -d app-db
cd ../backend && ./mvnw spring-boot:run

# Vedere le richieste salvate
docker exec app-postgres psql -U app_user -d app_db -c "SELECT id, status, sender FROM requests"

# Eseguire i test: serve Docker avviato, non docker compose
cd backend && ./mvnw verify
```

Nei test che avviano Spring (`*IT.java`) il database è un PostgreSQL temporaneo, avviato da
Testcontainers grazie a `backend/src/test/resources/config/application.yml`: non serve configurare
altro. È condiviso tra le classi di test, quindi ogni test usa ID dei messaggi diversi.

| Test | Cosa dimostra |
| --- | --- |
| `RequestStatusTest`, `OutcomeTest` | passaggi di stato, regole sull'esito |
| `RequestServiceImplIT` | salvataggio e rilettura, duplicati, errori, tentativi, modifiche contemporanee, riavvio |
| `RequestEventsIT` | due moduli finti partono da soli, uno dopo l'altro |
| `PocApplicationIT` | l'applicazione si avvia e crea le tabelle |
