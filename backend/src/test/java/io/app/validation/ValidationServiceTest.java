package io.app.validation;

import static io.app.shared.OutcomeStatus.DA_VERIFICARE;
import static io.app.shared.OutcomeStatus.NON_RIUSCITA;
import static io.app.shared.OutcomeStatus.VALIDATA;
import static io.app.shared.OutcomeType.ALTRO;
import static io.app.shared.OutcomeType.ASSISTENZA;
import static io.app.shared.OutcomeType.ORDINE;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;

import io.app.shared.ErrorCode;
import io.app.shared.ExtractedLine;
import io.app.shared.ExtractedOrder;
import io.app.shared.ExtractedTicket;
import io.app.shared.ExtractionFailure;
import io.app.shared.Interpretation;
import io.app.shared.Outcome;
import io.app.shared.OutcomeError;
import io.app.shared.OutcomeStatus;
import io.app.shared.RequestData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Casi O, DIV, S, M e ALT di docs/casi-di-test.md, con ciò che l'LLM ha letto già pronto. */
class ValidationServiceTest {

    private final ValidationService service = service(DA_VERIFICARE);

    // --- Ordini

    @Test
    void o1ValidOrder() {
        Outcome outcome = order("Mi servono 10 pezzi di AB-123",
                line("AB-123", 10, "pezzi", "Mi servono 10 pezzi di AB-123"));

        assertThat(outcome.status()).isEqualTo(VALIDATA);
        assertThat(outcome.errors()).isEmpty();
        assertThat(outcome.json()).hasToString("{\"idRichiesta\":\"REQ-001\",\"tipo\":\"ORDINE\","
                + "\"cliente\":\"CLI-001\",\"righe\":[{\"codiceArticolo\":\"AB-123\",\"quantita\":10,"
                + "\"unitaMisura\":\"pezzi\",\"testoOrigine\":\"Mi servono 10 pezzi di AB-123\","
                + "\"descrizione\":null}],\"spedizione\":{\"indirizzo\":null}}");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "O2  | Mandami 10 AB-123                         | AB-123             | 10",
        "O3  | AB-123 Vite M8x40 10 pz 2,50              | AB-123             | 10",
        "O5  | vorrei dieci pezzi di a b centoventitré   | a b centoventitré  | 10",
        "O6  | 10 pezzi di AB-123, anzi 20               | AB-123             | 20"
    })
    void validQuantities(String id, String text, String codeText, int quantity) {
        Outcome outcome = order(text,
                new ExtractedLine("AB-123", codeText, quantity, null, text, null));

        assertThat(outcome.status()).isEqualTo(VALIDATA);
        assertThat(outcome.json().at("/righe/0/codiceArticolo").asText()).isEqualTo("AB-123");
        assertThat(outcome.json().at("/righe/0/quantita").asInt()).isEqualTo(quantity);
        assertThat(outcome.json().at("/righe/0/unitaMisura").isNull()).isTrue();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "-", value = {
        "O4   | AB-123 Vite M8x40 10 pz 2,50 | AB-123 | AB-123 | 40 | QUANTITA_DISCORDANTE",
        "O7   | una decina di AB-123         | AB-123 | AB-123 | 10 | QUANTITA_INCERTA",
        "O8   | 2 scatole da 12 di AB-123    | AB-123 | AB-123 | 24 | QUANTITA_AMBIGUA",
        "O9   | 10 viti lunghe               | -      | -      | 10 | CODICE_ASSENTE",
        "O10  | Mandatemi AB-123             | AB-123 | AB-123 | -  | QUANTITA_ASSENTE",
        "O12  | 10 pezzi di AB-12            | AB-12  | AB-12  | 10 | CODICE_FUORI_FORMATO",
        "O13  | 10 pezzi di AB-123           | CD-999 | CD-999 | 10 | CODICE_ASSENTE",
        "O17a | 0 pezzi di AB-123            | AB-123 | AB-123 | 0  | QUANTITA_NON_INTERA_POSITIVA",
        "O17b | 1,5 pz di AB-123             | AB-123 | AB-123 | 1  | QUANTITA_NON_INTERA_POSITIVA"
    })
    void linesToVerify(String id, String text, String code, String codeText, Integer quantity,
            ErrorCode expected) {
        Outcome outcome = order(text,
                new ExtractedLine(code, codeText, quantity, null, text, null));

        assertThat(outcome.status()).isEqualTo(DA_VERIFICARE);
        assertThat(codes(outcome)).containsExactly(expected);
        // Il campo dubbio è null nel JSON: il valore letto sta solo nell'errore
        String field = expected.name().startsWith("CODICE") ? "codiceArticolo" : "quantita";
        assertThat(outcome.json().at("/righe/0/" + field).isNull()).isTrue();
        assertThat(outcome.errors().get(0).field()).isEqualTo("righe." + field);
    }

    @Test
    void o11NeitherCodeNorQuantity() {
        String text = "Vorrei ordinare le viti lunghe";
        Outcome outcome = order(text, new ExtractedLine(null, null, null, null, text, "viti"));

        assertThat(outcome.status()).isEqualTo(NON_RIUSCITA);
        assertThat(outcome.json()).isNull();
        assertThat(codes(outcome))
                .containsExactly(ErrorCode.CODICE_ASSENTE, ErrorCode.QUANTITA_ASSENTE);
    }

    @Test
    void o14SameCodeOnTwoLines() {
        Outcome outcome = order("5 AB-123 e altri 3 AB-123",
                line("AB-123", 5, null, "5 AB-123"), line("AB-123", 3, null, "altri 3 AB-123"));

        assertThat(outcome.status()).isEqualTo(VALIDATA);
        assertThat(outcome.json().at("/righe/0/quantita").asInt()).isEqualTo(5);
        assertThat(outcome.json().at("/righe/1/quantita").asInt()).isEqualTo(3);
    }

    @Test
    void o15ShippingAddress() {
        Outcome outcome = only(validate("10 AB-123 da spedire a [INDIRIZZO_1]", new ExtractedOrder(
                List.of(line("AB-123", 10, null, "10 AB-123")), "[INDIRIZZO_1]"), null));

        assertThat(outcome.status()).isEqualTo(VALIDATA);
        assertThat(outcome.json().at("/spedizione/indirizzo").asText()).isEqualTo("[INDIRIZZO_1]");
    }

    @Test
    void o16UnknownAddressBlocksTheWholeOrder() {
        // P4: una riga valida e una no, ma l'ordine non si divide
        Outcome outcome = only(validate("10 AB-123 e poi CD-456 da spedire a [INDIRIZZO_1]",
                new ExtractedOrder(List.of(line("AB-123", 10, null, "10 AB-123"),
                        line("CD-456", null, null, "CD-456")), "[INDIRIZZO_2]"), null));

        assertThat(outcome.status()).isEqualTo(DA_VERIFICARE);
        assertThat(outcome.json().at("/righe")).hasSize(2);
        assertThat(outcome.json().at("/spedizione/indirizzo").isNull()).isTrue();
        assertThat(codes(outcome)).contains(ErrorCode.SEGNAPOSTO_INESISTENTE);
    }

    @Test
    void o18UnitNotInTheText() {
        Outcome outcome = order("Mandami 10 AB-123",
                line("AB-123", 10, "scatole", "Mandami 10 AB-123"));

        assertThat(outcome.status()).isEqualTo(VALIDATA);
        assertThat(outcome.json().at("/righe/0/unitaMisura").isNull()).isTrue();
        assertThat(outcome.warnings()).hasSize(1).first().asString().contains("scatole");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"Vorrei 10 pezzi di AB-123"})
    void o19SourceNotInTheText(String source) {
        Outcome outcome = order("Mandami 10 AB-123", line("AB-123", 10, null, source));

        assertThat(outcome.status()).isEqualTo(DA_VERIFICARE);
        assertThat(codes(outcome)).containsExactly(ErrorCode.TESTO_ORIGINE_NON_TROVATO);
        assertThat(outcome.json().at("/righe/0/testoOrigine").isNull()).isTrue();
    }

    @Test
    void aSourceCutByTheLlmIsNeverValid() {
        Outcome outcome = order("2 scatole da 12 di AB-123",
                line("AB-123", 12, null, "12 di AB-123"));

        assertThat(outcome.status()).isEqualTo(DA_VERIFICARE);
        assertThat(codes(outcome)).containsExactly(ErrorCode.QUANTITA_AMBIGUA);
    }

    @Test
    void aFalseLineCannotHideTheCut() {
        List<Outcome> outcomes = validate("2 scatole da 12 di AB-123", new ExtractedOrder(List.of(
                new ExtractedLine(null, null, 2, "scatole", "2 scatole", null),
                line("AB-123", 12, null, "12 di AB-123")), null), null);

        assertThat(outcomes).extracting(Outcome::status).doesNotContain(VALIDATA);
    }

    // --- Divisione

    @Test
    void div1ValidAndPartialLines() {
        List<Outcome> outcomes = split(null, "AB-101", "AB-102", "AB-103", "AB-104", "partial");

        assertThat(outcomes).extracting(Outcome::status).containsExactly(VALIDATA, DA_VERIFICARE);
        assertThat(outcomes.get(0).json().at("/righe")).hasSize(4);
        assertThat(outcomes.get(0).errors()).isEmpty();
        assertThat(outcomes.get(1).json().at("/righe")).hasSize(1);
        // La posizione è quella nell'ordine letto, non nel nuovo ordine
        assertThat(outcomes.get(1).errors()).extracting(OutcomeError::line).containsExactly(5);
    }

    @Test
    void div2ValidAndEmptyLines() {
        List<Outcome> outcomes = split(null, "AB-101", "AB-102", "AB-103", "AB-104", "empty");

        assertThat(outcomes).extracting(Outcome::status).containsExactly(VALIDATA, NON_RIUSCITA);
        assertThat(outcomes.get(0).json().at("/righe")).hasSize(4);
        assertThat(outcomes.get(1).errors()).extracting(OutcomeError::line).containsOnly(5);
    }

    @Test
    void div3PartialAndEmptyLinesStayTogether() {
        List<Outcome> outcomes = split(null, "AB-101", "AB-102", "AB-103", "partial", "empty");

        assertThat(outcomes).extracting(Outcome::status).containsExactly(VALIDATA, DA_VERIFICARE);
        assertThat(outcomes.get(0).json().at("/righe")).hasSize(3);
        assertThat(outcomes.get(1).json().at("/righe")).hasSize(2);
    }

    @Test
    void div4OnlyPartialLines() {
        assertThat(only(split(null, "partial", "partial")).status()).isEqualTo(DA_VERIFICARE);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "")
    void div5NoLines(String lines) {
        Outcome outcome = only(validate("Vorrei fare un ordine",
                new ExtractedOrder(lines == null ? null : List.of(), null), null));

        assertThat(outcome.status()).isEqualTo(NON_RIUSCITA);
        assertThat(codes(outcome)).containsExactly(ErrorCode.RIGHE_ASSENTI);
    }

    @Test
    void div6AddressIsCopiedInBothOrders() {
        List<Outcome> outcomes = split("[INDIRIZZO_1]", "AB-101", "partial");

        assertThat(outcomes).hasSize(2).allSatisfy(outcome -> assertThat(
                outcome.json().at("/spedizione/indirizzo").asText()).isEqualTo("[INDIRIZZO_1]"));
    }

    // --- Assistenza

    @Test
    void s1ValidTicket() {
        Outcome outcome = ticket("5 pezzi dell'ordine 4567 sono arrivati rotti",
                ticketFor("4567"));

        assertThat(outcome.status()).isEqualTo(VALIDATA);
        assertThat(outcome.json().get("riferimentoOrdine").asText()).isEqualTo("4567");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "-", value = {
        "S2 | L'ultimo pacco era rotto                      | -",
        "S3 | Non riesco ad accedere al portale             | -",
        "S5 | Il pezzo AB-123 è rotto                       | 123",
        "-  | Il pezzo AB-123 è rotto                       | 4567",
        "-  | 5 pezzi dell'ordine 4567 sono arrivati rotti  | 5"
    })
    void orderReferenceMissingOrWrong(String id, String text, String reference) {
        Outcome outcome = ticket(text, ticketFor(reference));

        assertThat(outcome.status()).isEqualTo(DA_VERIFICARE);
        assertThat(codes(outcome)).containsExactly(ErrorCode.RIFERIMENTO_ORDINE_ASSENTE);
        assertThat(outcome.json().get("riferimentoOrdine").isNull()).isTrue();
    }

    @Test
    void aSpacedItemCodeIsNotAnOrderReference() {
        Outcome outcome = ticket("Il pezzo AB 123 è rotto",
                new ExtractedTicket("Rotto", "Pezzo rotto", "123", "AB-123", "AB 123"));

        assertThat(codes(outcome)).containsExactly(ErrorCode.RIFERIMENTO_ORDINE_ASSENTE);
        assertThat(outcome.json().get("codiceArticolo").asText()).isEqualTo("AB-123");
    }

    @Test
    void s4DescriptionMissingPrevails() {
        Outcome outcome = ticket("L'ordine 4567 è rotto",
                new ExtractedTicket(null, " ", null, null, null));

        assertThat(outcome.status()).isEqualTo(NON_RIUSCITA);
        assertThat(codes(outcome)).containsExactly(ErrorCode.DESCRIZIONE_ASSENTE);
    }

    @Test
    void ticketWithOtherDoubtfulFields() {
        Outcome outcome = ticket("L'ordine 4567 per [NOME_1] è rotto, codice AB-12",
                new ExtractedTicket(null, "Rotto, segnala [NOME_2]", "4567", "AB-12", "AB-12"));

        assertThat(outcome.status()).isEqualTo(DA_VERIFICARE);
        assertThat(codes(outcome)).containsExactly(ErrorCode.OGGETTO_ASSENTE,
                ErrorCode.SEGNAPOSTO_INESISTENTE, ErrorCode.CODICE_FUORI_FORMATO);
    }

    // --- Messaggi misti e altro

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "-", value = {
        "M1 | Mandatemi 5 AB-123, e l'ultimo pacco era rotto     | -    | DA_VERIFICARE",
        "M2 | Mandatemi 5 AB-123. L'ordine 4567 è arrivato rotto | 4567 | VALIDATA"
    })
    void orderAndTicket(String id, String text, String reference, OutcomeStatus ticketStatus) {
        List<Outcome> outcomes = validate(text, new ExtractedOrder(
                List.of(line("AB-123", 5, null, "Mandatemi 5 AB-123")), null), ticketFor(reference));

        assertThat(outcomes).extracting(Outcome::type).containsExactly(ORDINE, ASSISTENZA);
        assertThat(outcomes).extracting(Outcome::status).containsExactly(VALIDATA, ticketStatus);
    }

    @Test
    void m3SplitOrderAndTicket() {
        List<Outcome> outcomes = validate(
                "Mandatemi 5 AB-123 e una decina di CD-456. L'ultimo pacco era rotto.",
                new ExtractedOrder(List.of(line("AB-123", 5, null, "Mandatemi 5 AB-123"),
                        line("CD-456", 10, null, "una decina di CD-456")), null),
                ticketFor(null));

        assertThat(outcomes).extracting(Outcome::type)
                .containsExactly(ORDINE, ORDINE, ASSISTENZA);
        assertThat(outcomes).extracting(Outcome::status)
                .containsExactly(VALIDATA, DA_VERIFICARE, DA_VERIFICARE);
    }

    @Test
    void m4AFailedExtractionDoesNotStopTheOther() {
        List<Outcome> outcomes = service.validate(request("Mandatemi 5 AB-123, pacco rotto"),
                new Interpretation(new ExtractedOrder(
                        List.of(line("AB-123", 5, null, "Mandatemi 5 AB-123")), null), null, null,
                        null, List.of(new ExtractionFailure(ASSISTENZA, "timeout"))));

        assertThat(outcomes).extracting(Outcome::type).containsExactly(ORDINE, ASSISTENZA);
        assertThat(outcomes).extracting(Outcome::status).containsExactly(VALIDATA, NON_RIUSCITA);
        assertThat(codes(outcomes.get(1))).containsExactly(ErrorCode.ERRORE_TECNICO_LLM);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DA_VERIFICARE", "NON_RIUSCITA"})
    void alt1OtherMessagesFollowTheConfiguration(OutcomeStatus configured) {
        // Per ALTRO il cliente non è richiesto
        Outcome outcome = only(service(configured).validate(
                new RequestData("REQ-001", null, "Quanto costano 10 AB-123?"),
                new Interpretation(null, null, "Richiesta di prezzi", null, List.of())));

        assertThat(outcome.type()).isEqualTo(ALTRO);
        assertThat(outcome.status()).isEqualTo(configured);
        assertThat(outcome.json()).isNull();
        assertThat(outcome.warnings()).containsExactly("Richiesta di prezzi");
    }

    @Test
    void alt2UnhandledPartIsAWarning() {
        Outcome outcome = only(service.validate(
                request("Mandatemi 5 AB-123. Quanto costa il CD-456?"),
                new Interpretation(new ExtractedOrder(
                        List.of(line("AB-123", 5, null, "Mandatemi 5 AB-123")), null), null, null,
                        "Quanto costa il CD-456?", List.of())));

        assertThat(outcome.status()).isEqualTo(VALIDATA);
        assertThat(outcome.warnings()).hasSize(1).first().asString().contains("CD-456");
    }

    // --- Campi del core

    @ParameterizedTest
    @CsvSource(nullValues = "-", value = {
        "-, CLI-001, ID_RICHIESTA_ASSENTE", "REQ-001, -, CLIENTE_ASSENTE"
    })
    void t6MissingCoreFields(String requestId, String customerId, ErrorCode expected) {
        String text = "Mandatemi 5 AB-123, ordine 4567 rotto";
        List<Outcome> outcomes = service.validate(new RequestData(requestId, customerId, text),
                new Interpretation(new ExtractedOrder(
                        List.of(line("AB-123", 5, null, "Mandatemi 5 AB-123")), null),
                        ticketFor("4567"), null, null, null));

        assertThat(outcomes).hasSize(2).allSatisfy(outcome -> {
            assertThat(outcome.status()).isEqualTo(NON_RIUSCITA);
            assertThat(codes(outcome)).containsExactly(expected);
        });
    }

    // --- Supporto

    private static ValidationService service(OutcomeStatus otherOutcome) {
        return ConfiguredService.create(otherOutcome);
    }

    private static RequestData request(String text) {
        return new RequestData("REQ-001", "CLI-001", text);
    }

    private List<Outcome> validate(String text, ExtractedOrder order, ExtractedTicket ticket) {
        return service.validate(request(text),
                new Interpretation(order, ticket, null, null, List.of()));
    }

    private Outcome order(String text, ExtractedLine... lines) {
        return only(validate(text, new ExtractedOrder(List.of(lines), null), null));
    }

    private Outcome ticket(String text, ExtractedTicket ticket) {
        return only(validate(text, null, ticket));
    }

    /** Ordine con una riga per elemento: un codice, "partial" (solo il codice) o "empty". */
    private List<Outcome> split(String address, String... kinds) {
        List<ExtractedLine> lines = Arrays.stream(kinds).map(kind -> switch (kind) {
            case "partial" -> line("CD-456", null, null, "vorrei CD-456");
            case "empty" -> new ExtractedLine(null, null, null, null, "le viti lunghe", null);
            default -> line(kind, 10, "pz", "10 pz di " + kind);
        }).toList();
        String text = String.join("\n", lines.stream().map(ExtractedLine::sourceText).toList())
                + "\nSpedire a [INDIRIZZO_1]";
        return validate(text, new ExtractedOrder(lines, address), null);
    }

    private static ExtractedLine line(String code, Integer quantity, String unit, String source) {
        return new ExtractedLine(code, code, quantity, unit, source, null);
    }

    private static ExtractedTicket ticketFor(String orderReference) {
        return new ExtractedTicket("Merce danneggiata", "Pacco arrivato rotto", orderReference,
                null, null);
    }

    private static Outcome only(List<Outcome> outcomes) {
        assertThat(outcomes).hasSize(1);
        return outcomes.get(0);
    }

    private static List<ErrorCode> codes(Outcome outcome) {
        return outcome.errors().stream().map(OutcomeError::code).toList();
    }
}
