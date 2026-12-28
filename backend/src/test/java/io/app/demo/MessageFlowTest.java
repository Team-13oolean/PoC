package io.app.demo;

import static io.app.shared.OutcomeType.ORDER;
import static io.app.shared.OutcomeType.SUPPORT;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import io.app.interpretation.AiProperties;
import io.app.interpretation.Classification;
import io.app.interpretation.FakeLlmClient;
import io.app.interpretation.InterpretationService;
import io.app.interpretation.LlmCall;
import io.app.interpretation.LlmException;
import io.app.shared.ErrorCode;
import io.app.shared.ExtractedLine;
import io.app.shared.ExtractedOrder;
import io.app.shared.ExtractedTicket;
import io.app.shared.Outcome;
import io.app.shared.OutcomeType;
import io.app.shared.RequestData;
import io.app.validation.ValidationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** Casi M, T ed ALT2 di docs/casi-di-test.md dall'inizio alla fine, con LLM finto. */
@SpringBootTest(classes = ModelTrial.Modules.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE)
class MessageFlowTest {

    private static final LlmException TIMEOUT = new LlmException("tempo scaduto");
    private static final String MIXED = "Mandatemi 5 AB-123, e l'ultimo pacco era rotto";

    private final FakeLlmClient llm = new FakeLlmClient();
    @Autowired
    private AiProperties ai;
    @Autowired
    private ValidationService validation;

    @Test
    void m1OrderAndTicketWithoutReference() {
        llm.classifies(intents(ORDER, SUPPORT)).readsOrder(order(line("Mandatemi 5 AB-123", 5)))
                .readsTicket(ticket("l'ultimo pacco era rotto", null));

        assertThat(states(MIXED)).isEqualTo("ORDER:VALIDATED+SUPPORT:NEEDS_REVIEW");
    }

    @Test
    void m2OrderAndTicket() {
        llm.classifies(intents(ORDER, SUPPORT)).readsOrder(order(line("Mandatemi 5 AB-123", 5)))
                .readsTicket(ticket("L'ordine 4567 è arrivato rotto", "4567"));

        assertThat(states("Mandatemi 5 AB-123. L'ordine 4567 è arrivato rotto"))
                .isEqualTo("ORDER:VALIDATED+SUPPORT:VALIDATED");
    }

    @Test
    void m3SplitOrderAndTicket() {
        llm.classifies(intents(ORDER, SUPPORT))
                .readsOrder(order(line("Mandatemi 5 AB-123", 5),
                        new ExtractedLine("CD-456", "CD-456", null, null, "il CD-456", null)))
                .readsTicket(ticket("L'ordine 4567 è arrivato rotto", "4567"));

        assertThat(states("Mandatemi 5 AB-123 e il CD-456. L'ordine 4567 è arrivato rotto"))
                .isEqualTo("ORDER:NEEDS_REVIEW+ORDER:VALIDATED+SUPPORT:VALIDATED");
    }

    @Test
    void m4FailedExtractionDoesNotStopTheOther() {
        llm.classifies(intents(ORDER, SUPPORT)).readsOrder(order(line("Mandatemi 5 AB-123", 5)))
                .readsTicket(TIMEOUT);

        assertThat(states(MIXED)).isEqualTo("ORDER:VALIDATED+SUPPORT:FAILED");
    }

    @Test
    void alt2UnhandledPartIsAWarning() {
        llm.classifies(new Classification(Set.of(ORDER), null, "Quanto costa il CD-456?"))
                .readsOrder(order(line("Mandatemi 5 AB-123", 5)));

        List<Outcome> outcomes = process("Mandatemi 5 AB-123. Quanto costa il CD-456?");

        assertThat(TestMessage.describe(outcomes)).isEqualTo("ORDER:VALIDATED");
        assertThat(outcomes.getFirst().warnings()).singleElement().asString()
                .contains("Quanto costa il CD-456?");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  \n", "?!"})
    void t1EmptyTextFailsWithoutCallingTheModel(String text) {
        assertFailed(process(text), ErrorCode.TESTO_VUOTO);
        assertThat(llm.calls()).isEmpty();
    }

    @Test
    void t2AndT4TechnicalErrorsAreRetried() {
        llm.classifies(TIMEOUT, intents(ORDER))
                .readsOrder(new LlmException("risposta non leggibile come JSON"),
                        order(line("Mandatemi 5 AB-123", 5)));
        List<LlmCall> calls = new ArrayList<>();

        List<Outcome> outcomes = flow().process(
                new RequestData("REQ-001", "CLI-001", "Mandatemi 5 AB-123"), calls::add);

        assertThat(TestMessage.describe(outcomes)).isEqualTo("ORDER:VALIDATED");
        assertThat(calls).extracting(LlmCall::failed).containsExactly(true, false, true, false);
    }

    @Test
    void t3ModelThatNeverAnswersFails() {
        llm.classifies(TIMEOUT);

        assertFailed(process(MIXED), ErrorCode.ERRORE_TECNICO_LLM);
        assertThat(llm.calls()).hasSize(ai.maxAttempts());
    }

    @Test
    void everyExtractionFailedFails() {
        llm.classifies(intents(ORDER)).readsOrder(TIMEOUT);

        assertFailed(process(MIXED), ErrorCode.ERRORE_TECNICO_LLM);
    }

    @Test
    void t5InventedCodeIsNotRetried() {
        llm.classifies(intents(ORDER)).readsOrder(order(
                new ExtractedLine("CD-999", "CD-999", 5, null, "Mandatemi 5 AB-123", null)));

        assertThat(states("Mandatemi 5 AB-123")).isEqualTo("ORDER:NEEDS_REVIEW");
        assertThat(llm.operations()).containsExactly("classify", "extractOrder");
    }

    @Test
    void t6MissingCustomerFails() {
        llm.classifies(intents(ORDER)).readsOrder(order(line("Mandatemi 5 AB-123", 5)));

        List<Outcome> outcomes = flow().process(
                new RequestData("REQ-001", null, "Mandatemi 5 AB-123"), call -> { });

        assertThat(TestMessage.describe(outcomes)).isEqualTo("ORDER:FAILED");
    }

    @Test
    void t8CustomerIsNeverSentToTheModel() {
        llm.classifies(intents(ORDER, SUPPORT)).readsOrder(order(line("Mandatemi 5 AB-123", 5)))
                .readsTicket(ticket("l'ultimo pacco era rotto", null));

        process(MIXED);

        assertThat(llm.calls()).hasSize(3)
                .allSatisfy(call -> assertThat(call.text()).isEqualTo(MIXED));
    }

    private void assertFailed(List<Outcome> outcomes, ErrorCode code) {
        assertThat(TestMessage.describe(outcomes)).isEqualTo("FAILED");
        assertThat(outcomes.getFirst().errors()).singleElement()
                .extracting("code").isEqualTo(code);
    }

    private String states(String text) {
        return TestMessage.describe(process(text));
    }

    private List<Outcome> process(String text) {
        return flow().process(new RequestData("REQ-001", "CLI-001", text), call -> { });
    }

    private MessageFlow flow() {
        return new MessageFlow(new InterpretationService(llm, ai), validation);
    }

    private static Classification intents(OutcomeType... types) {
        return new Classification(Set.of(types), null, null);
    }

    private static ExtractedOrder order(ExtractedLine... lines) {
        return new ExtractedOrder(List.of(lines), null);
    }

    private static ExtractedLine line(String sourceText, int quantity) {
        return new ExtractedLine("AB-123", "AB-123", quantity, null, sourceText, null);
    }

    private static ExtractedTicket ticket(String description, String reference) {
        return new ExtractedTicket("Merce rotta", description, reference, null, null);
    }
}
