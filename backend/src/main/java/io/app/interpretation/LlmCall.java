package io.app.interpretation;

/**
 * Misure di un tentativo di chiamata al modello.
 *
 * @param attempt      numero del tentativo, da 1
 * @param waitedMs     attesa del proprio turno, non compresa nella durata
 * @param inputTokens  0 se la chiamata è fallita o il server non li comunica
 * @param outputTokens 0 se la chiamata è fallita o il server non li comunica
 * @param error        motivo del fallimento, {@code null} se la chiamata è riuscita
 */
public record LlmCall(Operation operation, int attempt, long waitedMs, long durationMs,
        int inputTokens, int outputTokens, String error) {

    /** Compito affidato al modello, con il nome usato nei log. */
    public enum Operation {
        CLASSIFICATION("classificazione"),
        ORDER_EXTRACTION("estrazione ORDER"),
        TICKET_EXTRACTION("estrazione SUPPORT");

        private final String label;

        Operation(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public boolean failed() {
        return error != null;
    }
}
