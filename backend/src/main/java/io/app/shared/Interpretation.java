package io.app.shared;

import java.util.List;

/**
 * Ciò che l'LLM ha letto nel messaggio, senza alcun giudizio.
 *
 * @param order         {@code null} se non c'è un ordine
 * @param ticket        {@code null} se non c'è un'assistenza
 * @param otherReason   motivo, valorizzato solo per ALTRO
 * @param unhandledPart parte non pertinente accanto a un ordine o a un'assistenza: diventa un avviso
 * @param failures      estrazioni fallite per errore tecnico
 */
public record Interpretation(
        ExtractedOrder order,
        ExtractedTicket ticket,
        String otherReason,
        String unhandledPart,
        List<ExtractionFailure> failures) {
}
