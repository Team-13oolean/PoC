package io.app.interpretation;

/**
 * Risposta del modello a una chiamata.
 *
 * @param inputTokens  token letti dal modello, 0 se il server non li comunica
 * @param outputTokens token scritti dal modello, 0 se il server non li comunica
 */
public record LlmAnswer<T>(T value, int inputTokens, int outputTokens) {
}
