/**
 * Nucleo comune: richieste, stati ed eventi. È il contratto tra i moduli: ognuno legge e scrive
 * solo tramite {@link io.app.core.RequestService} e non chiama direttamente gli altri.
 *
 * <p>Ogni passaggio di stato riuscito pubblica un evento con l'ID della richiesta, che fa partire
 * il modulo successivo:
 *
 * <pre>
 * register        -&gt; RequestReceived    -&gt; estrazione
 * markExtracted   -&gt; RequestExtracted   -&gt; interpretazione
 * markInterpreted -&gt; RequestInterpreted -&gt; validazione
 * markValidated   -&gt; RequestValidated   -&gt; integrazione B2B
 * retryForwarding -&gt; RequestValidated   -&gt; integrazione B2B (nuovo tentativo)
 * </pre>
 *
 * <p>{@code markFailed}, {@code markNeedsReview}, {@code markForwarded} e
 * {@code markForwardingFailed} non pubblicano nulla: la richiesta si ferma lì. Ogni richiesta ha un
 * solo {@linkplain io.app.core.Outcome esito}. La guida completa è in
 * {@code docs/moduli/nucleo-comune.md}.
 *
 * <p>Esempio di aggancio di un modulo. Lo stesso evento può arrivare due volte (ripresa di una
 * richiesta) e può riguardare più componenti (PDF e vocali), quindi prima si controllano stato e
 * canale. Il {@code try} racchiude solo il lavoro del modulo: un errore nel cambio di stato non
 * deve segnare come fallita una richiesta già andata avanti.
 *
 * <p>{@code @Async} è obbligatorio: senza, il metodo gira nella transazione appena conclusa e gli
 * eventi che pubblica non arrivano, quindi il modulo successivo non parte e non compare nessun errore.
 *
 * <pre>{@code
 * @Async
 * @TransactionalEventListener
 * void on(RequestReceived event) {
 *     Request request = requests.find(event.requestId());
 *     if (request.status() != RequestStatus.RECEIVED || request.channel() != Channel.EMAIL) {
 *         return;
 *     }
 *     String text;
 *     try {
 *         text = extractText(request);
 *     } catch (Exception e) {
 *         requests.markFailed(request.id(), e.getMessage());
 *         return;
 *     }
 *     requests.markExtracted(request.id(), text);
 * }
 * }</pre>
 */
package io.app.core;
