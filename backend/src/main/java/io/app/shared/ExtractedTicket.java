package io.app.shared;

/**
 * Richiesta di assistenza letta dall'LLM: ogni campo può essere {@code null}.
 *
 * @param itemCode     codice articolo convertito nel formato previsto
 * @param itemCodeText frammento del codice così come appare nel testo
 */
public record ExtractedTicket(
        String subject,
        String description,
        String orderReference,
        String itemCode,
        String itemCodeText) {
}
