package io.app.interpretation;

import io.app.shared.ExtractedOrder;
import io.app.shared.ExtractedTicket;

/**
 * Il modello visto dall'interpretazione. Nei test è finto, quello reale sta nel package {@code llm}.
 *
 * <p>Riceve solo il testo anonimizzato: l'ID del cliente non può arrivare al modello.
 *
 * <p>Ogni metodo fa una sola chiamata e lancia {@link LlmException} per gli errori tecnici: i nuovi
 * tentativi li gestisce {@link InterpretationService}.
 */
public interface LlmClient {

    LlmAnswer<Classification> classify(String text);

    LlmAnswer<ExtractedOrder> extractOrder(String text);

    LlmAnswer<ExtractedTicket> extractTicket(String text);
}
