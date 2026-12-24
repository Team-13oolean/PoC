# Nucleo comune

Conserva le richieste, ne tiene lo stato e avvisa il modulo successivo. Gli altri moduli lo usano
solo tramite `RequestService` e non si chiamano mai tra loro.

- **Package:** `io.app.core` (in `backend/src/main/java/io/app/core/`)
- **A che punto è:** è definito il contratto. Mancano l'implementazione di `RequestService` e il
  database (#2) e lo scheduler (#13).

## Stati di una richiesta

```mermaid
stateDiagram-v2
    [*] --> RICEVUTA
    RICEVUTA --> ESTRATTA
    ESTRATTA --> INTERPRETATA
    INTERPRETATA --> VALIDATA
    INTERPRETATA --> DA_VERIFICARE
    RICEVUTA --> NON_RIUSCITA
    ESTRATTA --> NON_RIUSCITA
    INTERPRETATA --> NON_RIUSCITA
    VALIDATA --> INOLTRATA
    VALIDATA --> INOLTRO_FALLITO
    INOLTRO_FALLITO --> VALIDATA : nuovo tentativo
    VALIDATA --> INTERPRETATA : rielaborazione
    DA_VERIFICARE --> INTERPRETATA : rielaborazione
    INOLTRATA --> [*]
    NON_RIUSCITA --> [*]
```

`INTERPRETATA`, `VALIDATA` e `INOLTRO_FALLITO` possono anche ripetersi: una nuova interpretazione,
un esito inviato mentre ne restano altri, l'invio di un altro esito mentre uno è ancora fallito.
A `INOLTRATA` si arriva solo da `VALIDATA`: per ritentare un inoltro fallito si torna prima lì.

## Flusso tra i moduli

```mermaid
flowchart TD
    M([E-mail o WhatsApp]) --> ACQ[Acquisizione]
    ACQ -->|register| DUP{Già registrato?}
    DUP -->|sì| SC([Scartato, nessun evento])
    DUP -->|no: RequestReceived| EST[Estrazione]
    EST -->|markFailed: file illeggibile| NR([NON_RIUSCITA])
    EST -->|markExtracted: RequestExtracted| INT[Interpretazione]
    INT -->|markFailed: testo vuoto o LLM in errore| NR
    INT -->|markInterpreted: RequestInterpreted| VAL[Validazione]
    VAL -->|markValidated: da 1 a 3 esiti| Q{Che esiti ci sono?}
    Q -->|tutti NON_RIUSCITA| NR
    Q -->|nessun valido, uno DA_VERIFICARE| DV([DA_VERIFICARE])
    Q -->|almeno uno VALIDATA: RequestValidated| B2B[Integrazione B2B]
    B2B -->|markForwarded su ogni esito valido| OK([INOLTRATA])
    B2B -->|markForwardingFailed| KO[INOLTRO_FALLITO]
    KO -.->|restano tentativi: retryForwarding, torna VALIDATA| B2B
    KO -->|tentativi esauriti| FERMA([Resta INOLTRO_FALLITO: serve una persona])
```

Se il programma si blocca a metà, lo scheduler (#13) ripubblica l'evento dello stato in cui la
richiesta è rimasta e si ripete solo il passo interrotto. Per gli invii guarda gli esiti e non solo
lo stato: un esito `VALIDATA` rimasto fermo va ripreso anche se la richiesta è `INOLTRO_FALLITO`.

## Esiti

La Validazione produce da uno a tre esiti, anche due dello stesso tipo (ordine diviso).

| Stato dell'esito | Significato | Chi lo imposta |
| --- | --- | --- |
| `VALIDATA` | JSON completo, pronto per l'inoltro | Validazione, o `retryForwarding` |
| `DA_VERIFICARE` | dati utili ma incompleti o dubbi | Validazione |
| `NON_RIUSCITA` | nessun dato utile o errore tecnico | Validazione |
| `INOLTRATA` | inviato all'applicativo | Integrazione |
| `INOLTRO_FALLITO` | invio non riuscito | Integrazione |

`NewOutcome` rifiuta un esito `VALIDATA` senza JSON, un esito `ALTRO` con JSON e gli stati di
inoltro.

Lo stato della richiesta riassume quelli degli esiti (`RequestStatus.fromOutcomes`). Vale il primo
caso presente:

1. almeno un `INOLTRO_FALLITO` → `INOLTRO_FALLITO`;
2. almeno un `VALIDATA` → `VALIDATA`;
3. almeno un `INOLTRATA` → `INOLTRATA`;
4. almeno un `DA_VERIFICARE` → `DA_VERIFICARE`;
5. altrimenti → `NON_RIUSCITA`.

Una richiesta `INOLTRATA` può quindi avere ancora esiti `DA_VERIFICARE`: per trovarli si guardano
gli esiti, non solo lo stato.

## Tentativi di inoltro

Ogni esito conta i propri invii in `forwardingAttempts`. Il massimo, compreso il primo, è
`app.integrazioni.erp.max-tentativi-inoltro` (di default 3). Raggiunto il massimo l'esito resta
`INOLTRO_FALLITO`: non diventa `NON_RIUSCITA`, perché i dati sono corretti e manca solo la
consegna.

Per ritentare, lo scheduler (#13) chiama `retryForwarding(id, massimo)`: gli esiti falliti che
hanno ancora tentativi tornano `VALIDATA` e il core pubblica `RequestValidated`. Il rilancio manuale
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
  estrazione si chiama `markInterpreted`, e la Validazione segna `NON_RIUSCITA` solo quell'esito.
- **Validazione:** costruisce i JSON finali, nel formato degli esempi in `samples/synthetic/`.

```java
requests.markValidated(requestId, List.of(
        new NewOutcome(OutcomeType.ORDINE, OutcomeStatus.VALIDATA, orderJson,
                List.of(), List.of()),
        new NewOutcome(OutcomeType.ASSISTENZA, OutcomeStatus.DA_VERIFICARE, supportJson,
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

- **Anonimizzazione:** nessuna issue del PoC la copre. Il core riceve il testo già anonimizzato e
  non conserva la corrispondenza tra segnaposto e valori originali.
- **ID del cliente:** chi sviluppa l'Acquisizione (#3, #8) deve ricavarlo dall'anagrafica.
- **Messaggi `ALTRO`:** per ora `DA_VERIFICARE`; il gruppo deve decidere se scartarli.
- **Formato dell'ordine:** `samples/synthetic/ordine_sintetico_001.json` è cambiato (riguarda #6,
  #7 e #15).

## Come eseguirlo

```bash
cd backend && ./mvnw verify
```
