# Nucleo comune

Conserva le richieste, ne tiene lo stato e avvisa il modulo successivo. Gli altri moduli lo usano
solo tramite `RequestService` e non si chiamano mai tra loro.

- **Package:** `io.app.core` (in `backend/src/main/java/io/app/core/`)
- **A che punto è:** funziona con le richieste in memoria (`RequestServiceImpl`): si perdono al
  riavvio. Mancano il database (#2), che la sostituirà senza cambiare `RequestService`, e lo
  scheduler (#13).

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
    VALIDATED --> INTERPRETED : rielaborazione
    NEEDS_REVIEW --> INTERPRETED : rielaborazione
    FORWARDED --> [*]
    FAILED --> [*]
```

`INTERPRETED`, `VALIDATED` e `FORWARDING_FAILED` possono anche ripetersi: una nuova interpretazione,
un esito inviato mentre ne restano altri, l'invio di un altro esito mentre uno è ancora fallito.
A `FORWARDED` si arriva solo da `VALIDATED`: per ritentare un inoltro fallito si torna prima lì.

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
    VAL -->|markValidated: da 1 a 3 esiti| Q{Che esiti ci sono?}
    Q -->|tutti FAILED| NR
    Q -->|nessun valido, uno NEEDS_REVIEW| DV([NEEDS_REVIEW])
    Q -->|almeno uno VALIDATED: RequestValidated| B2B[Integrazione B2B]
    B2B -->|markForwarded su ogni esito valido| OK([FORWARDED])
    B2B -->|markForwardingFailed| KO[FORWARDING_FAILED]
    KO -.->|restano tentativi: retryForwarding, torna VALIDATED| B2B
    KO -->|tentativi esauriti| FERMA([Resta FORWARDING_FAILED: serve una persona])
```

Se il programma si blocca a metà, lo scheduler (#13) ripubblica l'evento dello stato in cui la
richiesta è rimasta e si ripete solo il passo interrotto. Per gli invii guarda gli esiti e non solo
lo stato: un esito `VALIDATED` rimasto fermo va ripreso anche se la richiesta è `FORWARDING_FAILED`.

## Esiti

La Validazione produce da uno a tre esiti, anche due dello stesso tipo (ordine diviso).

| Stato dell'esito | Significato | Chi lo imposta |
| --- | --- | --- |
| `VALIDATED` | JSON completo, pronto per l'inoltro | Validazione, o `retryForwarding` |
| `NEEDS_REVIEW` | dati utili ma incompleti o dubbi | Validazione |
| `FAILED` | nessun dato utile o errore tecnico | Validazione |
| `FORWARDED` | inviato all'applicativo | Integrazione |
| `FORWARDING_FAILED` | invio non riuscito | Integrazione |

`NewOutcome` rifiuta un esito `VALIDATED` senza JSON, un esito `OTHER` con JSON e gli stati di
inoltro.

Lo stato della richiesta riassume quelli degli esiti (`RequestStatus.fromOutcomes`). Vale il primo
caso presente:

1. almeno un `FORWARDING_FAILED` → `FORWARDING_FAILED`;
2. almeno un `VALIDATED` → `VALIDATED`;
3. almeno un `FORWARDED` → `FORWARDED`;
4. almeno un `NEEDS_REVIEW` → `NEEDS_REVIEW`;
5. altrimenti → `FAILED`.

Una richiesta `FORWARDED` può quindi avere ancora esiti `NEEDS_REVIEW`: per trovarli si guardano
gli esiti, non solo lo stato.

## Allegati

`register` salva i file prima di registrare la richiesta, in `data/incoming_raw/<ID richiesta>/`
(ignorata da Git) con i nomi `1.pdf`, `2.ogg`... Il nome originale resta in `Attachment.fileName()`, il
file si legge da `Attachment.path()`. Se un file non si salva, `register` lancia un'eccezione e il
messaggio non risulta registrato: l'Acquisizione lo segna come letto solo dopo `register`.

La cartella si cambia con `app.core.cartella-allegati` (variabile `ATTACHMENTS_DIR`). Il valore
predefinito vale avviando da `backend/`; da un'altra cartella va indicato un percorso assoluto.

## Tentativi di inoltro

Ogni esito conta i propri invii in `forwardingAttempts`. Il massimo, compreso il primo, è
`app.integrazioni.erp.max-tentativi-inoltro` (di default 3). Raggiunto il massimo l'esito resta
`FORWARDING_FAILED`: non diventa `FAILED`, perché i dati sono corretti e manca solo la
consegna.

Per ritentare, lo scheduler (#13) chiama `retryForwarding(id, massimo)`: gli esiti falliti che
hanno ancora tentativi tornano `VALIDATED` e il core pubblica `RequestValidated`. Il rilancio manuale
non fa parte del PoC.

## Cosa usa ogni modulo

| Modulo | Legge | Scrive |
| --- | --- | --- |
| Acquisizione | | `register(NewRequest)` |
| Estrazione | `find` | `markExtracted` o `markFailed` |
| Interpretazione | `find` | `markInterpreted` o `markFailed` |
| Validazione | `find` | `markValidated` |
| Integrazione B2B | `find` | `markForwarded` o `markForwardingFailed`, un esito alla volta |
| Scheduler | `findAll` | `retryForwarding` |
| Monitoraggio | `findAll`, `history` | |

- **Acquisizione:** ricava l'ID del cliente dall'anagrafica (in locale simulata da WireMock) e lo
  passa in `customerId`; `null` se il mittente non è riconosciuto.
- **Estrazione:** il testo passato a `markExtracted` è già anonimizzato.
- **Interpretazione:** il formato di `interpretationJson` è libero, lo concordano Interpretazione e
  Validazione. L'ID del cliente non va inviato all'LLM. Se in un messaggio misto fallisce una sola
  estrazione si chiama `markInterpreted`, e la Validazione segna `FAILED` solo quell'esito.
- **Validazione:** costruisce i JSON finali, nel formato degli esempi in `samples/synthetic/`.

```java
requests.markValidated(requestId, List.of(
        new NewOutcome(OutcomeType.ORDER, OutcomeStatus.VALIDATED, orderJson,
                List.of(), List.of()),
        new NewOutcome(OutcomeType.SUPPORT, OutcomeStatus.NEEDS_REVIEW, supportJson,
                List.of(new OutcomeError("riferimentoOrdine", null, "MANCANTE",
                        "Manca il numero d'ordine", null)),
                List.of())));
```

- **Integrazione B2B:** invia ogni esito da inoltrare e ne segna il risultato.

```java
for (Outcome outcome : requests.find(requestId).outcomes()) {
    if (!outcome.status().canBeForwarded()) {
        continue;
    }
    try {
        send(outcome.json());
    } catch (Exception e) {
        requests.markForwardingFailed(requestId, outcome.id(), e.getMessage());
        continue;
    }
    requests.markForwarded(requestId, outcome.id());
}
```

## Punti aperti

- **Allegati:** sono salvati in chiaro, mentre l'Analisi dei Requisiti chiede di cifrarli (R59-F-O).
- **Anonimizzazione:** nessuna issue del PoC la copre. Il core riceve il testo già anonimizzato e
  non conserva la corrispondenza tra segnaposto e valori originali.
- **ID del cliente:** chi sviluppa l'Acquisizione (#3, #8) deve ricavarlo dall'anagrafica.
- **Messaggi `OTHER`:** per ora `NEEDS_REVIEW`; il gruppo deve decidere se scartarli.
- **Formato dell'ordine:** `samples/synthetic/ordine_sintetico_001.json` è cambiato (riguarda #6,
  #7 e #15).

## Come eseguirlo

```bash
cd backend && ./mvnw verify
```
