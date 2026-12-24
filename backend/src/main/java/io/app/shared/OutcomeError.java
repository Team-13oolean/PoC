package io.app.shared;

/**
 * Problema trovato in un esito.
 *
 * @param line      posizione della riga nell'ordine letto, da 1; {@code null} se non riguarda una riga
 * @param readValue valore scartato: sta solo qui, mai nel JSON
 */
public record OutcomeError(
        String field,
        Integer line,
        ErrorCode code,
        String message,
        String readValue) {
}
