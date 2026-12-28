package io.app.interpretation;

import static io.app.shared.OutcomeType.ORDER;
import static io.app.shared.OutcomeType.OTHER;
import static io.app.shared.OutcomeType.SUPPORT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.Set;

import io.app.shared.ExtractedLine;
import io.app.shared.ExtractedOrder;
import io.app.shared.ExtractedTicket;
import io.app.shared.ExtractionFailure;
import io.app.shared.Interpretation;
import io.app.shared.OutcomeType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EmptySource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** Casi T e M4 di docs/casi-di-test.md per la parte di interpretazione, con LLM finto. */
@ExtendWith(OutputCaptureExtension.class)
class InterpretationServiceTest {

    private static final String TEXT = "Mandatemi 5 AB-123, e l'ultimo pacco era rotto";
    private static final ExtractedOrder AN_ORDER = new ExtractedOrder(List.of(new ExtractedLine(
            "AB-123", "AB-123", 5, null, "Mandatemi 5 AB-123", null)), null);
    private static final ExtractedTicket A_TICKET = new ExtractedTicket(
            "Pacco rotto", "L'ultimo pacco era rotto", null, null, null);
    private static final LlmException TIMEOUT = new LlmException("timeout");
    private static final LlmException MALFORMED = new LlmException("JSON non leggibile");

    private final FakeLlmClient llm = new FakeLlmClient();

    // --- Classificazione ed estrazione

    @Test
    void orderOnly() {
        llm.classifies(intents(ORDER)).readsOrder(AN_ORDER);

        assertThat(interpret()).isEqualTo(
                new Interpretation(AN_ORDER, null, null, null, List.of()));
        assertThat(llm.operations()).containsExactly("classify", "extractOrder");
    }

    @Test
    void ticketOnly() {
        llm.classifies(intents(SUPPORT)).readsTicket(A_TICKET);

        assertThat(interpret()).isEqualTo(
                new Interpretation(null, A_TICKET, null, null, List.of()));
        assertThat(llm.operations()).containsExactly("classify", "extractTicket");
    }

    @Test
    void orderAndTicket() {
        llm.classifies(intents(ORDER, SUPPORT)).readsOrder(AN_ORDER).readsTicket(A_TICKET);

        assertThat(interpret()).isEqualTo(
                new Interpretation(AN_ORDER, A_TICKET, null, null, List.of()));
        assertThat(llm.operations()).containsExactly("classify", "extractOrder", "extractTicket");
    }

    @Test
    void otherIsNotExtracted() {
        llm.classifies(new Classification(Set.of(OTHER), "Richiesta di prezzi", null));

        assertThat(interpret()).isEqualTo(
                new Interpretation(null, null, "Richiesta di prezzi", null, List.of()));
        assertThat(llm.operations()).containsExactly("classify");
    }

    @ParameterizedTest
    @NullSource
    @EmptySource
    void unknownIntentIsOther(Set<OutcomeType> none) {
        llm.classifies(new Classification(none, null, null));

        assertThat(interpret()).isEqualTo(
                new Interpretation(null, null, null, null, List.of()));
        assertThat(llm.operations()).containsExactly("classify");
    }

    @Test
    void otherBesideAnOrderBecomesUnhandledPart() {
        assertThat(unhandledPart(Set.of(ORDER), null, "prezzo di CD-456"))
                .isEqualTo("prezzo di CD-456");
        assertThat(unhandledPart(Set.of(ORDER, OTHER), "chiede un prezzo", "prezzo di CD-456"))
                .isEqualTo("prezzo di CD-456");
        assertThat(unhandledPart(Set.of(ORDER, OTHER), "chiede un prezzo", " "))
                .isEqualTo("chiede un prezzo");
        // L'avviso non va perso nemmeno se il modello non spiega
        assertThat(unhandledPart(Set.of(ORDER, OTHER), null, null)).isEqualTo("non specificata");
        assertThat(unhandledPart(Set.of(ORDER), null, null)).isNull();
    }

    // --- Testo vuoto

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   ", "\n\t", "\u00a0\u200b", "--- ... ---"})
    void t1EmptyTextNeverReachesTheModel(String text) {
        assertThatThrownBy(() -> service(llm, 3).interpret(text))
                .isInstanceOf(InterpretationFailedException.class);
        assertThat(llm.calls()).isEmpty();
    }

    // --- Tentativi

    @Test
    void t2TimeoutThenAnswer(CapturedOutput output) {
        llm.classifies(TIMEOUT, intents(ORDER)).readsOrder(AN_ORDER);

        assertThat(interpret().order()).isEqualTo(AN_ORDER);
        assertThat(llm.operations()).containsExactly("classify", "classify", "extractOrder");
        assertThat(output.getOut().lines().filter(line -> line.contains("fallito: timeout")))
                .singleElement().asString()
                .contains("LLM classificazione", "modello=modello-di-prova", "tentativo=1/3");
    }

    @Test
    void t3TimeoutUntilTheLimit() {
        llm.classifies(TIMEOUT);

        assertThatThrownBy(this::interpret)
                .isInstanceOf(InterpretationFailedException.class)
                .hasMessageContaining("timeout");
        assertThat(llm.operations()).containsExactly("classify", "classify", "classify");
    }

    @Test
    void t3TheLimitComesFromConfiguration() {
        llm.classifies(TIMEOUT);

        assertThatThrownBy(() -> service(llm, 1).interpret(TEXT))
                .isInstanceOf(InterpretationFailedException.class);
        assertThat(llm.calls()).hasSize(1);
    }

    @Test
    void t4MalformedAnswerThenValid() {
        llm.classifies(intents(ORDER)).readsOrder(MALFORMED, AN_ORDER);

        assertThat(interpret()).isEqualTo(
                new Interpretation(AN_ORDER, null, null, null, List.of()));
        assertThat(llm.operations()).containsExactly("classify", "extractOrder", "extractOrder");
    }

    @Test
    void emptyAnswerIsRetried() {
        llm.classifies(null, intents(ORDER)).readsOrder(null, AN_ORDER);

        assertThat(interpret().order()).isEqualTo(AN_ORDER);
        assertThat(llm.calls()).hasSize(4);
    }

    @Test
    void everyCallHasItsOwnAttempts() {
        llm.classifies(TIMEOUT, TIMEOUT, intents(ORDER, SUPPORT))
                .readsOrder(TIMEOUT, TIMEOUT, AN_ORDER)
                .readsTicket(TIMEOUT, TIMEOUT, A_TICKET);

        assertThat(interpret()).isEqualTo(
                new Interpretation(AN_ORDER, A_TICKET, null, null, List.of()));
        assertThat(llm.calls()).hasSize(9);
    }

    @Test
    void t5InventedCodeIsReportedWithoutRetrying() {
        var invented = new ExtractedOrder(List.of(new ExtractedLine(
                "CD-999", "CD-999", 5, null, "Mandatemi 5 CD-999", null)), null);
        llm.classifies(intents(ORDER)).readsOrder(invented);

        assertThat(interpret().order()).isEqualTo(invented);
        assertThat(llm.operations()).containsExactly("classify", "extractOrder");
    }

    @Test
    void missingDataIsReportedWithoutRetrying() {
        var empty = new ExtractedOrder(null, null);
        llm.classifies(intents(ORDER)).readsOrder(empty);

        assertThat(interpret().order()).isEqualTo(empty);
        assertThat(llm.operations()).containsExactly("classify", "extractOrder");
    }

    @Test
    void aBugIsNotRetried() {
        llm.classifies(new IllegalStateException("difetto"));

        assertThatThrownBy(this::interpret).isInstanceOf(IllegalStateException.class);
        assertThat(llm.calls()).hasSize(1);
    }

    // --- Estrazioni fallite

    @Test
    void m4FailedTicketDoesNotStopTheOrder() {
        llm.classifies(intents(ORDER, SUPPORT)).readsOrder(AN_ORDER).readsTicket(TIMEOUT);

        assertThat(interpret()).isEqualTo(new Interpretation(AN_ORDER, null, null, null,
                List.of(new ExtractionFailure(SUPPORT, "timeout"))));
        assertThat(llm.calls()).hasSize(5);
    }

    @Test
    void failedOrderDoesNotStopTheTicket() {
        llm.classifies(intents(ORDER, SUPPORT)).readsOrder(MALFORMED).readsTicket(A_TICKET);

        assertThat(interpret()).isEqualTo(new Interpretation(null, A_TICKET, null, null,
                List.of(new ExtractionFailure(ORDER, "JSON non leggibile"))));
    }

    @Test
    void allExtractionsFailed() {
        llm.classifies(intents(ORDER, SUPPORT)).readsOrder(TIMEOUT).readsTicket(TIMEOUT);

        assertThatThrownBy(this::interpret).isInstanceOf(InterpretationFailedException.class)
                .hasMessageContaining("timeout");
    }

    @Test
    void theOnlyExtractionFailed() {
        llm.classifies(intents(SUPPORT)).readsTicket(TIMEOUT);

        assertThatThrownBy(this::interpret).isInstanceOf(InterpretationFailedException.class);
    }

    // --- Ciò che arriva al modello e ai log

    @Test
    void theModelReceivesTheTextUnchanged() {
        String text = "  Mandatemi 5 AB-123 a [INDIRIZZO_1]\n";
        llm.classifies(intents(ORDER, SUPPORT)).readsOrder(AN_ORDER).readsTicket(A_TICKET);

        service(llm, 3).interpret(text);

        assertThat(llm.calls()).extracting(FakeLlmClient.Call::text).containsOnly(text);
    }

    @Test
    void logsTheDurationOfEveryCall(CapturedOutput output) {
        llm.classifies(intents(ORDER, SUPPORT)).readsOrder(AN_ORDER).readsTicket(A_TICKET);

        interpret();

        assertThat(output.getOut().lines().filter(line -> line.contains("LLM ")))
                .hasSize(3)
                .allSatisfy(line -> assertThat(line)
                        .containsPattern("modello=modello-di-prova tentativo=1/3 durata=\\d+ ms")
                        .doesNotContain(TEXT));
    }

    private Interpretation interpret() {
        return service(llm, 3).interpret(TEXT);
    }

    private static String unhandledPart(Set<OutcomeType> intents, String reason, String part) {
        var fake = new FakeLlmClient()
                .classifies(new Classification(intents, reason, part)).readsOrder(AN_ORDER);
        return service(fake, 3).interpret(TEXT).unhandledPart();
    }

    private static Classification intents(OutcomeType... types) {
        return new Classification(Set.of(types), null, null);
    }

    private static InterpretationService service(LlmClient llm, int maxAttempts) {
        return new InterpretationService(llm, new AiProperties("http://localhost", null,
                "modello-di-prova", 0, Duration.ofSeconds(1), maxAttempts));
    }
}
