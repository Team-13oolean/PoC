package io.app.interpretation;

import io.app.shared.ExtractedOrder;
import io.app.shared.ExtractedTicket;

/**
 * Il modello visto dall'interpretazione. Nei test è finto, quello reale sta nel package {@code llm}.
 *
 * <p>Riceve solo il testo anonimizzato: l'ID del cliente non può arrivare al modello.
 */
public interface LlmClient {

    Classification classify(String text);

    ExtractedOrder extractOrder(String text);

    ExtractedTicket extractTicket(String text);
}
