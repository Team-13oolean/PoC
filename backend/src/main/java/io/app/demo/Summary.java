package io.app.demo;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToLongFunction;

import io.app.interpretation.LlmCall;

/** Riepilogo di una prova: una riga di {@code riepilogo.csv}, da usare nei grafici. */
final class Summary {

    private Summary() {
    }

    /**
     * @param firstCallMs durata della prima chiamata, che comprende il caricamento del modello
     * @param elapsedMs   durata di tutta la prova: con più richieste insieme è minore della somma
     */
    static Map<String, Object> columns(List<MessageRun> runs, long firstCallMs, long elapsedMs) {
        long outputTokens = sum(runs, run -> run.sum(LlmCall::outputTokens));
        long callsMs = sum(runs, run -> run.sum(LlmCall::durationMs));
        List<Long> durations = runs.stream().map(MessageRun::durationMs).sorted().toList();

        Map<String, Object> columns = new LinkedHashMap<>();
        columns.put("messaggi", runs.size());
        columns.put("stati_corretti", runs.stream().filter(MessageRun::hasExpectedOutcomes).count());
        columns.put("campi_corretti", sum(runs, run -> run.quality().correctFields()));
        columns.put("campi_totali", sum(runs, run -> run.quality().totalFields()));
        columns.put("validati_sbagliati", sum(runs, run -> run.quality().wrongValidated()));
        columns.put("corretti_non_validati", sum(runs, run -> run.quality().correctNotValidated()));
        columns.put("errori_tecnici", runs.stream().filter(MessageRun::hasTechnicalError).count());
        columns.put("chiamate", sum(runs, run -> run.calls().size()));
        columns.put("tentativi_falliti", sum(runs, MessageRun::failedCalls));
        columns.put("token_ingresso", sum(runs, run -> run.sum(LlmCall::inputTokens)));
        columns.put("token_uscita", outputTokens);
        columns.put("token_al_secondo", callsMs == 0 ? 0 : outputTokens * 1000 / callsMs);
        columns.put("prima_chiamata_ms", firstCallMs);
        columns.put("durata_mediana_ms", median(durations));
        columns.put("durata_peggiore_ms", durations.getLast());
        columns.put("durata_prova_ms", elapsedMs);
        return columns;
    }

    private static long median(List<Long> sorted) {
        int middle = sorted.size() / 2;
        return sorted.size() % 2 == 1 ? sorted.get(middle)
                : (sorted.get(middle - 1) + sorted.get(middle)) / 2;
    }

    private static long sum(List<MessageRun> runs, ToLongFunction<MessageRun> measure) {
        return runs.stream().mapToLong(measure).sum();
    }
}
