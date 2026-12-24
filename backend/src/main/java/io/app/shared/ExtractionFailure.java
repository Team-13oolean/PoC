package io.app.shared;

/** Estrazione non riuscita per un errore tecnico dell'LLM. */
public record ExtractionFailure(OutcomeType type, String reason) {
}
