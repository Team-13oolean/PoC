package io.app.demo;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToLongFunction;

import io.app.interpretation.LlmCall;
import io.app.shared.ErrorCode;
import io.app.shared.Outcome;

/**
 * Un messaggio elaborato una volta.
 *
 * @param durationMs dall'inizio alla fine, comprese attese e validazione
 * @param quality    confronto con i valori attesi
 */
record MessageRun(TestMessage message, int repetition, List<Outcome> outcomes, List<LlmCall> calls,
        long durationMs, Quality quality) {

    MessageRun(TestMessage message, int repetition, List<Outcome> outcomes, List<LlmCall> calls,
            long durationMs) {
        this(message, repetition, outcomes, calls, durationMs, Quality.of(message, outcomes));
    }

    boolean hasExpectedOutcomes() {
        return TestMessage.describe(outcomes).equals(message.expected());
    }

    boolean hasTechnicalError() {
        return outcomes.stream().flatMap(outcome -> outcome.errors().stream())
                .anyMatch(error -> error.code() == ErrorCode.ERRORE_TECNICO_LLM);
    }

    long failedCalls() {
        return calls.stream().filter(LlmCall::failed).count();
    }

    long sum(ToLongFunction<LlmCall> measure) {
        return calls.stream().mapToLong(measure).sum();
    }

    /** Colonne di {@code esecuzioni.csv}. Il testo del messaggio non si salva, basta il suo codice. */
    Map<String, Object> columns() {
        Map<String, Object> columns = new LinkedHashMap<>();
        columns.put("messaggio", message.id());
        columns.put("ripetizione", repetition);
        columns.put("stati_attesi", message.expected());
        columns.put("stati_ottenuti", TestMessage.describe(outcomes));
        columns.put("campi_corretti", quality.correctFields());
        columns.put("campi_totali", quality.totalFields());
        columns.put("validati_sbagliati", quality.wrongValidated());
        columns.put("corretti_non_validati", quality.correctNotValidated());
        columns.put("chiamate", calls.size());
        columns.put("tentativi_falliti", failedCalls());
        columns.put("token_ingresso", sum(LlmCall::inputTokens));
        columns.put("token_uscita", sum(LlmCall::outputTokens));
        columns.put("attesa_ms", sum(LlmCall::waitedMs));
        columns.put("durata_classificazione_ms",
                sum(call -> isClassification(call) ? call.durationMs() : 0));
        columns.put("durata_estrazioni_ms",
                sum(call -> isClassification(call) ? 0 : call.durationMs()));
        columns.put("durata_totale_ms", durationMs);
        return columns;
    }

    private static boolean isClassification(LlmCall call) {
        return call.operation() == LlmCall.Operation.CLASSIFICATION;
    }
}
