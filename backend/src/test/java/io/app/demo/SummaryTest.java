package io.app.demo;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;

import io.app.interpretation.LlmCall;
import org.junit.jupiter.api.Test;

class SummaryTest {

    @Test
    void medianAndWorstDuration() {
        assertThat(summary(300, 100, 9000))
                .containsEntry("durata_mediana_ms", 300L).containsEntry("durata_peggiore_ms", 9000L);
        assertThat(summary(400, 100, 200, 9000)).containsEntry("durata_mediana_ms", 300L);
    }

    /** 20 token in due chiamate da 500 ms: la prima, fallita, conta nel tempo ma non nei token. */
    @Test
    void tokensPerSecondIncludeFailedCalls() {
        assertThat(summary(1000)).containsEntry("token_uscita", 20L)
                .containsEntry("token_al_secondo", 20L).containsEntry("tentativi_falliti", 1L);
    }

    private static Map<String, Object> summary(long... durations) {
        var message = new TestMessage("A", "testo", List.of());
        var calls = List.of(
                new LlmCall(LlmCall.Operation.CLASSIFICATION, 1, 0, 500, 0, 0, "tempo scaduto"),
                new LlmCall(LlmCall.Operation.CLASSIFICATION, 2, 0, 500, 100, 20, null));
        return Summary.columns(LongStream.of(durations)
                .mapToObj(ms -> new MessageRun(message, 1, List.of(), calls, ms)).toList(), 0, 0);
    }
}
