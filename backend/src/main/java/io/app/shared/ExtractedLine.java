package io.app.shared;

/**
 * Riga d'ordine letta dall'LLM: ogni campo può essere {@code null}.
 *
 * @param itemCode     codice articolo convertito nel formato previsto
 * @param itemCodeText frammento del codice così come appare nel testo
 * @param quantity     {@code Integer} e non {@code int}: se manca deve restare {@code null}, non
 *                     diventare 0
 * @param sourceText   frase del messaggio da cui è stata letta la riga
 */
public record ExtractedLine(
        String itemCode,
        String itemCodeText,
        Integer quantity,
        String unitOfMeasure,
        String sourceText,
        String description) {
}
