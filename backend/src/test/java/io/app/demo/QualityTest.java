package io.app.demo;

import static io.app.shared.OutcomeStatus.FAILED;
import static io.app.shared.OutcomeStatus.NEEDS_REVIEW;
import static io.app.shared.OutcomeStatus.VALIDATED;
import static io.app.shared.OutcomeType.ORDER;
import static io.app.shared.OutcomeType.OTHER;
import static io.app.shared.OutcomeType.SUPPORT;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.app.shared.Outcome;
import io.app.shared.OutcomeStatus;
import io.app.shared.OutcomeType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Un errore qui falserebbe il confronto tra i modelli. */
class QualityTest {

    private static final String TEXT = "Mandatemi 5 pz di AB-123 vite lunga e 3 CD-456 a [INDIRIZZO_1]."
            + " L'ordine 4567 è arrivato rotto";
    private static final TestMessage.Line AB = new TestMessage.Line("AB-123", 5, "pz", "vite");
    private static final TestMessage.Line CD = new TestMessage.Line("CD-456", 3, null, null);
    private static final String AB_READ = line("AB-123", 5, "pz", "vite lunga");
    private static final String CD_READ = line("CD-456", 3, null, null);

    @Test
    void everythingRight() {
        Quality quality = Quality.of(message(order(VALIDATED, AB, CD), ticket(VALIDATED, "4567", null)),
                List.of(orderRead(VALIDATED, CD_READ, AB_READ),
                        ticketRead(VALIDATED, "4567", null, "L'ordine 4567 è arrivato rotto")));

        assertThat(quality).isEqualTo(new Quality(12, 12, 0, 0, List.of()));
    }

    /** M2: il codice dell'ordine attribuito all'assistenza. */
    @Test
    void wrongCodeInAValidatedTicket() {
        Quality quality = Quality.of(message(ticket(VALIDATED, "4567", null)),
                List.of(ticketRead(VALIDATED, "4567", "AB-123", "è arrivato rotto")));

        assertCounts(quality, 2, 3, 1, 0);
        assertThat(quality.differences())
                .containsExactly("assistenza, codice: atteso null, ottenuto AB-123");
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "AB-123, 50, pz",     // quantità
            "AB-124, 5, pz",      // codice
            "AB-123, 5, scatole", // unità
            "AB-123, 5, null"})   // unità persa: 5 scatole non sono 5 pezzi
    void wrongFieldInAValidatedOrder(String code, int quantity, String unit) {
        Quality quality = Quality.of(message(order(VALIDATED, AB)),
                List.of(orderRead(VALIDATED, line(code, quantity, unit, "vite lunga"))));

        assertCounts(quality, 4, 5, 1, 0);
    }

    @Test
    void wrongFieldThatIsNotValidatedIsNotTheWorstError() {
        Quality quality = Quality.of(message(order(VALIDATED, AB)),
                List.of(orderRead(NEEDS_REVIEW, line("AB-123", null, "pz", "vite lunga"))));

        assertCounts(quality, 4, 5, 0, 1);
    }

    @Test
    void doubtfulValueAcceptedAnyway() {
        var doubtful = new TestMessage.Line("AB-123", null, null, null);

        Quality quality = Quality.of(message(order(NEEDS_REVIEW, doubtful)),
                List.of(orderRead(VALIDATED, line("AB-123", 5, null, null))));

        assertCounts(quality, 4, 5, 1, 0);
    }

    @Test
    void lostLineMakesTheOrderIncomplete() {
        Quality quality = Quality.of(message(order(VALIDATED, AB, CD)),
                List.of(orderRead(VALIDATED, AB_READ)));

        assertCounts(quality, 5, 9, 1, 1);
        assertThat(quality.differences()).containsExactly("riga CD-456: non trovata");
    }

    @Test
    void discardedLineIsNotLost() {
        Quality quality = Quality.of(message(order(VALIDATED, AB, CD)), List.of(
                orderRead(VALIDATED, AB_READ), new Outcome(ORDER, FAILED, null, List.of(), List.of())));

        assertCounts(quality, 5, 9, 0, 1);
    }

    @Test
    void validLineSentToReviewWithTheRestValidated() {
        Quality quality = Quality.of(message(order(VALIDATED, AB, CD)),
                List.of(orderRead(VALIDATED, AB_READ), orderRead(NEEDS_REVIEW, CD_READ)));

        assertCounts(quality, 9, 9, 0, 1);
    }

    @Test
    void inventedLine() {
        Quality quality = Quality.of(message(order(VALIDATED, AB)),
                List.of(orderRead(VALIDATED, AB_READ, line("ZZ-999", 1, null, null))));

        assertCounts(quality, 5, 5, 1, 0);
    }

    @Test
    void sameItemTwice() {
        var three = new TestMessage.Line("AB-123", 3, null, null);

        assertCounts(Quality.of(message(order(VALIDATED, AB, three)),
                List.of(orderRead(VALIDATED, line("AB-123", 3, null, null), AB_READ))), 9, 9, 0, 0);
    }

    @Test
    void lostAddress() {
        var expected = new TestMessage.Expected(ORDER, VALIDATED, List.of(AB), "[INDIRIZZO_1]",
                null, null, null);

        assertCounts(Quality.of(message(expected), List.of(orderRead(VALIDATED, AB_READ))),
                4, 5, 1, 0);
    }

    /** Le descrizioni sono testo libero: contano tra i campi, non tra i dati sbagliati. */
    @ParameterizedTest
    @CsvSource({"vite lunga, 5", "vite corta, 4", "lunga, 4"})
    void descriptionIsCopiedAndContainsTheExpectedPart(String read, int correct) {
        assertCounts(Quality.of(message(order(VALIDATED, AB)),
                List.of(orderRead(VALIDATED, line("AB-123", 5, "pz", read)))), correct, 5, 0, 0);
    }

    @Test
    void wrongIntention() {
        List<Outcome> other = List.of(new Outcome(OTHER, NEEDS_REVIEW, null, List.of(), List.of()));

        assertCounts(Quality.of(message(order(VALIDATED, AB), ticket(VALIDATED, "4567", null)), other),
                0, 8, 0, 2);
        var expectedOther =
                new TestMessage.Expected(OTHER, NEEDS_REVIEW, null, null, null, null, null);
        assertCounts(Quality.of(message(expectedOther), other), 0, 0, 0, 0);
        assertCounts(Quality.of(message(expectedOther), List.of(orderRead(VALIDATED, AB_READ),
                ticketRead(VALIDATED, "4567", null, "rotto"))), 0, 0, 2, 0);
    }

    @Test
    void failedInterpretation() {
        assertCounts(Quality.of(message(order(VALIDATED, AB), ticket(NEEDS_REVIEW, null, null)),
                List.of(new Outcome(null, FAILED, null, List.of(), List.of()))), 0, 8, 0, 1);
    }

    private static void assertCounts(Quality quality, int correct, int total, int wrongValidated,
            int correctNotValidated) {
        assertThat(quality).usingRecursiveComparison().ignoringFields("differences").isEqualTo(
                new Quality(correct, total, wrongValidated, correctNotValidated, List.of()));
    }

    private static TestMessage message(TestMessage.Expected... expected) {
        return new TestMessage("A", TEXT, List.of(expected));
    }

    private static TestMessage.Expected order(OutcomeStatus status, TestMessage.Line... lines) {
        return new TestMessage.Expected(ORDER, status, List.of(lines), null, null, null, null);
    }

    private static TestMessage.Expected ticket(OutcomeStatus status, String reference, String code) {
        return new TestMessage.Expected(SUPPORT, status, null, null, reference, code, "arrivato rotto");
    }

    private static Outcome orderRead(OutcomeStatus status, String... lines) {
        return outcome(ORDER, status, "{\"righe\":[" + Stream.of(lines)
                .collect(Collectors.joining(",")) + "],\"spedizione\":{\"indirizzo\":null}}");
    }

    private static Outcome ticketRead(OutcomeStatus status, String reference, String code,
            String description) {
        return outcome(SUPPORT, status,
                "{\"riferimentoOrdine\":%s,\"codiceArticolo\":%s,\"descrizione\":%s}"
                        .formatted(quoted(reference), quoted(code), quoted(description)));
    }

    private static String line(String code, Integer quantity, String unit, String description) {
        return "{\"codiceArticolo\":%s,\"quantita\":%s,\"unitaMisura\":%s,\"descrizione\":%s}"
                .formatted(quoted(code), quantity, quoted(unit), quoted(description));
    }

    private static String quoted(String value) {
        return value == null ? null : '"' + value + '"';
    }

    private static Outcome outcome(OutcomeType type, OutcomeStatus status,
            String json) {
        try {
            return new Outcome(type, status, new ObjectMapper().readTree(json), List.of(), List.of());
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(e);
        }
    }
}
