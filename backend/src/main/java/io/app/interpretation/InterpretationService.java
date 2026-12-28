package io.app.interpretation;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.function.Function;

import io.app.shared.ExtractedOrder;
import io.app.shared.ExtractedTicket;
import io.app.shared.ExtractionFailure;
import io.app.shared.Interpretation;
import io.app.shared.OutcomeType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;

/**
 * Ricava dal testo ciò che il cliente chiede: una chiamata per classificare il messaggio, poi una
 * per ogni intenzione trovata. Riporta ciò che il modello ha letto, senza giudicarlo.
 */
@Service
public class InterpretationService {

    private static final Logger log = LoggerFactory.getLogger(InterpretationService.class);

    private final LlmClient llm;
    private final String modelName;
    private final int maxAttempts;
    /** Turni per chiamare il modello, assegnati in ordine di arrivo. */
    private final Semaphore slots;

    public InterpretationService(LlmClient llm, AiProperties properties) {
        this.llm = llm;
        this.modelName = properties.modelName();
        this.maxAttempts = properties.maxAttempts();
        this.slots = new Semaphore(properties.maxConcurrentCalls(), true);
    }

    /**
     * @param text testo estratto e già anonimizzato
     * @throws InterpretationFailedException se il testo è vuoto o illeggibile, oppure se falliscono
     *                                       la classificazione o tutte le estrazioni
     */
    public Interpretation interpret(String text) {
        if (!isReadable(text)) {
            throw new InterpretationFailedException("Testo del messaggio vuoto o illeggibile");
        }

        Classification classification;
        try {
            classification = call("classificazione", llm::classify, text);
        } catch (LlmException e) {
            throw new InterpretationFailedException(
                    "Classificazione non riuscita: " + e.getMessage(), e);
        }

        Set<OutcomeType> intents = classification.intents() == null
                ? Set.of() : classification.intents();
        boolean hasOrder = intents.contains(OutcomeType.ORDER);
        boolean hasTicket = intents.contains(OutcomeType.SUPPORT);
        if (!hasOrder && !hasTicket) {
            return new Interpretation(null, null, firstNotBlank(classification.otherReason(),
                    classification.unhandledPart()), null, List.of());
        }

        List<ExtractionFailure> failures = new ArrayList<>();
        ExtractedOrder order = hasOrder
                ? extract(OutcomeType.ORDER, llm::extractOrder, text, failures) : null;
        ExtractedTicket ticket = hasTicket
                ? extract(OutcomeType.SUPPORT, llm::extractTicket, text, failures) : null;
        if (order == null && ticket == null) {
            throw new InterpretationFailedException(
                    "Estrazione non riuscita: " + failures.getFirst().reason());
        }
        return new Interpretation(order, ticket, null, unhandledPart(classification, intents),
                List.copyOf(failures));
    }

    /** @return {@code null} se l'estrazione è fallita: il motivo viene aggiunto a {@code failures} */
    private <T> T extract(OutcomeType type, Function<String, T> request, String text,
            List<ExtractionFailure> failures) {
        try {
            return call("estrazione " + type, request, text);
        } catch (LlmException e) {
            failures.add(new ExtractionFailure(type, e.getMessage()));
            return null;
        }
    }

    /**
     * Chiama il modello e riprova solo per errori tecnici. Ogni tentativo aspetta il proprio turno:
     * con troppe chiamate insieme il modello rallenta e scadono tutte. Le durate nei log servono a
     * confrontare modelli e hardware, quindi l'attesa è indicata a parte.
     */
    private <T> T call(String operation, Function<String, T> request, String text) {
        for (int attempt = 1; ; attempt++) {
            long queued = System.nanoTime();
            awaitTurn();
            long start = System.nanoTime();
            long waited = (start - queued) / 1_000_000;
            try {
                T response = request.apply(text);
                if (response == null) {
                    throw new LlmException("risposta vuota");
                }
                log.info("LLM {}: modello={} tentativo={}/{} attesa={} ms durata={} ms", operation,
                        modelName, attempt, maxAttempts, waited, millisSince(start));
                return response;
            } catch (LlmException e) {
                log.warn("LLM {}: modello={} tentativo={}/{} attesa={} ms durata={} ms, fallito: {}",
                        operation, modelName, attempt, maxAttempts, waited, millisSince(start),
                        e.getMessage());
                if (attempt >= maxAttempts) {
                    throw e;
                }
            } finally {
                slots.release();
            }
        }
    }

    private void awaitTurn() {
        try {
            slots.acquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException("chiamata interrotta", e);
        }
    }

    /** OTHER accanto a un ordine o a un'assistenza non blocca: chi legge riceve un avviso. */
    private static String unhandledPart(Classification classification, Set<OutcomeType> intents) {
        if (!intents.contains(OutcomeType.OTHER)) {
            return classification.unhandledPart();
        }
        String part = firstNotBlank(classification.unhandledPart(), classification.otherReason());
        return part == null ? "non specificata" : part;
    }

    /** Senza lettere né cifre non c'è nulla da interpretare. */
    private static boolean isReadable(String text) {
        return text != null && text.codePoints().anyMatch(Character::isLetterOrDigit);
    }

    private static String firstNotBlank(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first;
        }
        return second != null && !second.isBlank() ? second : null;
    }

    private static long millisSince(long start) {
        return (System.nanoTime() - start) / 1_000_000;
    }
}
