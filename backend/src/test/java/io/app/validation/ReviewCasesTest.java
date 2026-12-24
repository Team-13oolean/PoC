package io.app.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.List;

import io.app.shared.ErrorCode;
import io.app.shared.ExtractedLine;
import io.app.shared.ExtractedOrder;
import io.app.shared.ExtractedTicket;
import io.app.shared.Interpretation;
import io.app.shared.Outcome;
import io.app.shared.OutcomeError;
import io.app.shared.OutcomeStatus;
import io.app.shared.RequestData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Casi R di docs/casi-di-test.md: letture sbagliate da fermare e messaggi corretti da accettare. */
class ReviewCasesTest {

    private final ValidationService service = ConfiguredService.create();

    /** L'ultima colonna è la frase d'origine; se manca è il testo intero. "\n" è un a capo. */
    @ParameterizedTest(name = "{0}: {1}")
    @CsvSource(delimiter = '|', value = {
        // R1: quantità di un'altra riga
        "R1  | Mandami AB-123 e 5 pezzi di CD-456       | AB-123   | 5   |",
        "R1  | Mandami AB-123 e 5 pezzi di CD-456       | AB-123   | 5   | AB-123 e 5 pezzi",
        "R1  | Mandami AB-123 e 5 pezzi di CD-4567      | AB-123   | 5   | AB-123 e 5 pezzi",
        "R1  | Mandami AB-123 e 5 CD-4567               | AB-123   | 5   |",
        "R1  | Mandami AB-123 e 5 pezzi di rondelle     | AB-123   | 5   |",
        "R1  | Mandami 5 rondelle e AB-123              | AB-123   | 5   |",
        "R1  | Mandami ab 123 e 5 pezzi di cd 456       | ab 123   | 5   |",
        "R1  | AB-123 5 di CD-456                       | AB-123   | 5   | AB-123 5",
        // R2: contenuto della confezione
        "R2  | AB-123 in confezioni da 100              | AB-123   | 100 |",
        "R2  | AB-123 in confezioni da 100 pezzi        | AB-123   | 100 |",
        "R2  | vorrei le scatole da 12 di AB-123        | AB-123   | 12  |",
        "R2  | AB-123 confezione 100 pz                 | AB-123   | 100 |",
        "R2  | AB-123 confezione: 100 pz                | AB-123   | 100 |",
        "R2  | AB-123 10 pz per confezione              | AB-123   | 10  |",
        "R2  | AB-123 10 pz/conf                        | AB-123   | 10  |",
        // R5: incertezza
        "R5  | all'incirca 10 AB-123                    | AB-123   | 10  |",
        "R5  | all’incirca 10 AB-123                    | AB-123   | 10  |",
        "R5  | fino a 10 AB-123                         | AB-123   | 10  |",
        "R5  | più di 10 AB-123                         | AB-123   | 10  |",
        "R5  | meno di 10 AB-123                        | AB-123   | 10  |",
        "R5  | più o meno 10 AB-123                     | AB-123   | 10  |",
        "R5  | max 10 AB-123                            | AB-123   | 10  |",
        "R5  | min. 10 AB-123                           | AB-123   | 10  | 10 AB-123",
        "R5  | ca. 10 AB-123                            | AB-123   | 10  | 10 AB-123",
        "R5  | forse 10 AB-123                          | AB-123   | 10  |",
        "R5  | forse 10 AB-123                          | AB-123   | 10  | 10 AB-123",
        "R5  | 10 AB-123, forse                         | AB-123   | 10  | 10 AB-123",
        "R5  | tipo 10 AB-123                           | AB-123   | 10  |",
        "R5  | sui 10 AB-123                            | AB-123   | 10  |",
        "R5  | intorno ai 10 AB-123                     | AB-123   | 10  |",
        "R5  | 10 o più AB-123                          | AB-123   | 10  |",
        "R5  | 10 AB-123 o più                          | AB-123   | 10  |",
        "R5  | ~10 AB-123                               | AB-123   | 10  |",
        "R5  | 10+ AB-123                               | AB-123   | 10  |",
        "R5  | <10 AB-123                               | AB-123   | 10  |",
        "R5  | AB-123 10?                               | AB-123   | 10  |",
        "R5  | AB-123 10-                               | AB-123   | 10  |",
        "R5  | direi 10 AB-123                          | AB-123   | 10  |",
        "R5  | non mandatemi 10 AB-123                  | AB-123   | 10  |",
        // R6: migliaia
        "R6  | 10 mila pezzi di AB-123                  | AB-123   | 10  |",
        "R6  | 10mila pezzi di AB-123                   | AB-123   | 10  |",
        // R8: colonne lette una dopo l'altra
        "R8  | AB-123\\nCD-456\\n10\\n5                 | CD-456   | 10  | CD-456\\n10",
        "R8  | AB-123\\n10\\n25                         | AB-123   | 10  | AB-123\\n10",
        // R9: spazi tipografici dentro la frase
        "R9  | 2 scatole da 12\u2009di AB-123           | AB-123   | 12  | 12 di AB-123",
        "R9  | 2 scatole da 12 di\u200b AB-123          | AB-123   | 12  | 12 di AB-123",
        // R10, R11: correzioni
        "R10 | 10 AB-123 anziché 20                     | AB-123   | 20  |",
        "R10 | 10 distanziali 20 AB-123                 | AB-123   | 20  |",
        "R11 | 10 AB-123 per favore, no 20              | AB-123   | 10  | 10 AB-123",
        "R11 | 10 AB-123 grazie, scusa volevo dire venti | AB-123  | 10  | 10 AB-123",
        "R11 | 10 AB-123 grazie, no aspetta             | AB-123   | 10  | 10 AB-123",
        // R12: abbreviazioni
        "R12 | 2 conf. da 12 di AB-123                  | AB-123   | 12  | 12 di AB-123",
        "R12 | 2 conf. 12 AB-123                        | AB-123   | 12  | 12 AB-123",
        "R12 | 2 scat. 12 AB-123                        | AB-123   | 12  | 12 AB-123",
        // R13: numeri che non sono quantità
        "R13 | AB-123 sconto 20%                        | AB-123   | 20  |",
        "R13 | AB-123 sconto 20 per cento               | AB-123   | 20  |",
        "R13 | AB-123 come da fattura 88                | AB-123   | 88  |",
        "R13 | ordine 4567 AB-123                       | AB-123   | 4567 |",
        "R13 | AB-123 lotto 88                          | AB-123   | 88  |",
        "R13 | AB-123 lotto n. 88                       | AB-123   | 88  |",
        "R13 | AB-123 diametro 12                       | AB-123   | 12  |",
        "R13 | AB-123 prezzo: 12                        | AB-123   | 12  |",
        "R13 | AB-123 DIN 933                           | AB-123   | 933 |"
    })
    void doubtfulQuantitiesAreNeverValid(String id, String text, String codeText, int quantity,
            String source) {
        String code = codeText.toUpperCase().replace(' ', '-');
        Outcome outcome = order(text, new ExtractedLine(
                code, codeText, quantity, null, source == null ? text : source, null));

        assertThat(outcome.status()).isEqualTo(OutcomeStatus.DA_VERIFICARE);
        assertThat(outcome.json().at("/righe/0/quantita").isNull()).isTrue();
    }

    @ParameterizedTest(name = "{0}: {1}")
    @CsvSource(delimiter = '|', value = {
        // R16: caratteri tipografici
        "R16 | Mi servono 10 pezzi dell’articolo AB-123 | AB-123 | 10 | 10 pezzi dell'articolo AB-123",
        "R16 | Mi servono 10 pezzi dell'articolo AB-123 | AB-123 | 10 | 10 pezzi dell’articolo AB-123",
        "R16 | Mi servono 10 pezzi di AB–123            | AB-123 | 10 | 10 pezzi di AB-123",
        // R17: l'LLM non ha riportato il frammento
        "R17 | Mandami 10 AB-123                        |        | 10 |",
        // R18: forme compatte
        "R18 | 10xAB-123                                | AB-123 | 10 |",
        "R18 | 10 x AB-123                              | AB-123 | 10 |",
        "R18 | AB-123,10                                | AB-123 | 10 |",
        "R18 | AB-123:10 pz                             | AB-123 | 10 |",
        "R18 | AB-123: 10                               | AB-123 | 10 |",
        // R19: altri numeri comuni
        "R19 | ordine 4567: 10 pz AB-123                | AB-123 | 10 |",
        "R19 | Rif. ordine n. 4567 mandatemi 10 AB-123  | AB-123 | 10 |",
        "R19 | AB-123 DIN 933 10 pz                     | AB-123 | 10 |",
        "R19 | AB-123 classe 8.8 10 pz                  | AB-123 | 10 |",
        "R19 | 10 AB-123 entro 3 gg                     | AB-123 | 10 |",
        "R19 | 10 AB-123 entro le 14:30                 | AB-123 | 10 |",
        "R19 | 10 AB-123 sconto 20%                     | AB-123 | 10 |",
        "R19 | 10 AB-123 IVA 22%                        | AB-123 | 10 |",
        "R19 | 10 AB-123 entro il 12                    | AB-123 | 10 |",
        // Una colonna per riga, con un solo articolo
        "R8  | AB-123\\n10 pz\\n2,50                    | AB-123 | 10 |"
    })
    void ordinaryMessagesAreValid(String id, String text, String codeText, int quantity,
            String source) {
        Outcome outcome = order(text, new ExtractedLine(
                "AB-123", codeText, quantity, null, source == null ? text : source, null));

        assertThat(outcome.errors()).isEmpty();
        assertThat(outcome.status()).isEqualTo(OutcomeStatus.VALIDATA);
        assertThat(outcome.json().at("/righe/0/quantita").asInt()).isEqualTo(quantity);
    }

    /** Le parole della descrizione letta dall'LLM sono note, ma non possono coprire un dubbio. */
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
        "AB-123 Vite zincata 10 pz       | Vite zincata       | VALIDATA",
        "10 rondelle AB-123              | rondelle           | VALIDATA",
        "AB-123 Vite zincata 10 pz       |                    | DA_VERIFICARE",
        "AB-123 Vite zincata 10          | Vite zincata       | DA_VERIFICARE",
        "AB-123 Vite zincata 10 pz       | Vite inox zincata  | DA_VERIFICARE",
        "AB-123 scatola da 10 pz         | scatola da 10 pz   | DA_VERIFICARE",
        "AB-123 vite forse 10 pz         | vite forse         | DA_VERIFICARE"
    })
    void descriptionWordsAreKnown(String text, String description, OutcomeStatus expected) {
        Outcome outcome = order(text,
                new ExtractedLine("AB-123", "AB-123", 10, null, text, description));

        assertThat(outcome.status()).isEqualTo(expected);
    }

    @Test
    void theErrorNamesTheUnknownWord() {
        Outcome outcome = order("direi 10 AB-123", line("AB-123", 10, "direi 10 AB-123"));

        assertThat(outcome.errors()).hasSize(1).first().satisfies(error -> {
            assertThat(error.code()).isEqualTo(ErrorCode.QUANTITA_INCERTA);
            assertThat(error.message()).contains("direi");
        });
    }

    /** Un testo privo di senso non deve bloccare il modulo. */
    @ParameterizedTest
    @ValueSource(strings = {"[", "1x", "a1-", "cento "})
    void meaninglessTextIsHandledQuickly(String piece) {
        String text = piece.repeat(20_000) + " 10 AB-123";

        assertTimeoutPreemptively(Duration.ofSeconds(10),
                () -> order(text, line("AB-123", 10, "10 AB-123")));
    }

    // --- Più righe

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "Mandami 5 AB-123 e 3 CD-456", "5 AB-123 3 CD-456", "5 pz di AB-123, 3 pz di CD-456",
        "AB-123 5 pz, CD-456 3 pz", "AB-123 5 CD-456 3", "AB-123, 5 pezzi, CD-456, 3 pezzi",
        "AB-123: 5 pz; CD-456: 3 pz", "5 AB-123\\n3 CD-456", "AB-123 5 pz\\nCD-456 3 pz",
        "AB-123 5 pz. CD-456 3 pz.", "- 5 AB-123\\n- 3 CD-456", "1) 5 AB-123\\n2) 3 CD-456",
        "AB-123,5\\nCD-456,3"
    })
    void eachQuantityGoesToItsLine(String text) {
        String all = text.replace("\\n", "\n");
        int second = all.contains("AB-123") && all.indexOf("AB-123") < all.indexOf('5')
                ? all.indexOf("CD-456") : all.indexOf('3', all.indexOf("AB-123") + 6);
        List<Outcome> right = lines(text, line("AB-123", 5, strip(all.substring(0, second))),
                line("CD-456", 3, strip(all.substring(second))));
        List<Outcome> swapped = lines(text, line("AB-123", 3, strip(all.substring(0, second))),
                line("CD-456", 5, strip(all.substring(second))));

        assertThat(right).extracting(Outcome::status).containsExactly(OutcomeStatus.VALIDATA);
        assertThat(swapped).extracting(Outcome::status)
                .containsExactly(OutcomeStatus.DA_VERIFICARE);
    }

    @Test
    void r4OverlappingLinesDoNotExplainEachOther() {
        String text = "2 scatole da 12 di AB-123";

        assertThat(lines(text, line("AB-123", 12, "12 di AB-123"), line("AB-123", 12, text)))
                .extracting(Outcome::status).containsExactly(OutcomeStatus.DA_VERIFICARE);
    }

    @Test
    void r4ALineRepeatedByTheLlmIsValidOnce() {
        List<Outcome> outcomes = lines("Mandami 5 AB-123",
                line("AB-123", 5, "Mandami 5 AB-123"), line("AB-123", 5, "5 AB-123"));

        assertThat(outcomes).extracting(Outcome::status)
                .containsExactly(OutcomeStatus.VALIDATA, OutcomeStatus.DA_VERIFICARE);
        assertThat(outcomes.get(0).json().at("/righe")).hasSize(1);
    }

    @Test
    void r4TheSameLineWrittenTwiceIsValidTwice() {
        List<Outcome> outcomes = lines("5 AB-123\n5 AB-123",
                line("AB-123", 5, "5 AB-123"), line("AB-123", 5, "5 AB-123"));

        assertThat(outcomes).extracting(Outcome::status).containsExactly(OutcomeStatus.VALIDATA);
        assertThat(outcomes.get(0).json().at("/righe")).hasSize(2);
    }

    @ParameterizedTest(name = "R8: {0} x {1}")
    @CsvSource({"AB-123, 10", "CD-456, 10", "CD-456, 5"})
    void r8ColumnsCannotBePaired(String code, int quantity) {
        String text = "AB-123\nCD-456\n10\n5";

        assertThat(lines(text, line(code, quantity, text))).extracting(Outcome::status)
                .containsExactly(OutcomeStatus.DA_VERIFICARE);
    }

    // --- Codice dettato

    @ParameterizedTest(name = "R7: {0}")
    @CsvSource(delimiter = '|', value = {
        "ab cento ventitré pezzi     | ab cento | AB-100 | 23",
        "ab cento venti tre pezzi    | ab cento | AB-100 | 23",
        "AB-12 3 pezzi, anzi 10      | AB-12 3  | AB-123 | 10"
    })
    void r7ACodeNextToANumberIsAmbiguous(String text, String codeText, String code, int quantity) {
        Outcome outcome = order(text, new ExtractedLine(code, codeText, quantity, null, text, null));

        assertThat(outcome.status()).isEqualTo(OutcomeStatus.DA_VERIFICARE);
        assertThat(codes(outcome)).contains(ErrorCode.CODICE_AMBIGUO);
    }

    @ParameterizedTest(name = "R7: {0}")
    @CsvSource(delimiter = '|', value = {
        "ordine 4567, si è rotto ab cento ventitré | ab cento | AB-100",
        "ordine 4567, si è rotto AB-12 3           | AB-12 3  | AB-123"
    })
    void r7InTicketsToo(String text, String codeText, String code) {
        Outcome outcome = ticket(text,
                new ExtractedTicket("Rotto", "Pezzo rotto", "4567", code, codeText));

        assertThat(codes(outcome)).containsExactly(ErrorCode.CODICE_AMBIGUO);
    }

    // --- Riferimento d'ordine

    @ParameterizedTest(name = "R3: {0}")
    @CsvSource(delimiter = '|', value = {
        "L'ultimo ordine è arrivato rotto          | ultimo ordine",
        "L'ordine è arrivato rotto                 | ordine",
        "Il pezzo AB 123 è rotto                   | 123",
        "Problema con la fattura 1234              | 1234",
        "Ordine rotto, vedi DDT 1234               | 1234",
        "L'ordine del 12/01/2027 è rotto           | 12/01/2027",
        "Ordine 12/01/2027 rotto                   | 12/01/2027",
        "Ho fatto un ordine 5 pezzi rotti          | 5",
        "Ho fatto un ordine 5 AB-123 e sono rotti  | 5",
        "Ordine AB-123 rotto                       | AB-123",
        "Ordine 4567 rotto                         | ordine 4567",
        "Ordine 4567 rotto                         | 456"
    })
    void r3NotAnOrderNumber(String text, String reference) {
        Outcome outcome = ticket(text,
                new ExtractedTicket("Rotto", "Pacco rotto", reference, null, null));

        assertThat(codes(outcome)).containsExactly(ErrorCode.RIFERIMENTO_ORDINE_ASSENTE);
    }

    @ParameterizedTest(name = "R3: {0}")
    @CsvSource(delimiter = '|', value = {
        "L'ordine 4567 è arrivato rotto            | 4567",
        "dell’ordine n. 4567                       | 4567",
        "ordine n.4567 rotto                       | 4567",
        "ordine n° 4567 rotto                      | 4567",
        "Ordine numero 4567, pacco rotto           | 4567",
        "Ord. 4567/27 rotto                        | 4567/27",
        "ordine: ORD-2027-15 rotto                 | ORD-2027-15",
        "ordine di acquisto 4567 rotto             | 4567"
    })
    void r3OrderNumbers(String text, String reference) {
        Outcome outcome = ticket(text,
                new ExtractedTicket("Rotto", "Pacco rotto", reference, null, null));

        assertThat(outcome.status()).isEqualTo(OutcomeStatus.VALIDATA);
    }

    // --- Indirizzo, unità e testo assente

    @ParameterizedTest(name = "R14: {0}")
    @ValueSource(strings = {"[NOME_1]", "[indirizzo_1]", "spedire a [INDIRIZZO_1]", "[INDIRIZZO_9]"})
    void r14NotAnAddress(String address) {
        String text = "10 AB-123 per [NOME_1], spedire a [INDIRIZZO_1]";
        List<Outcome> outcomes = service.validate(request(text), new Interpretation(
                new ExtractedOrder(List.of(line("AB-123", 10, "10 AB-123")), address), null, null,
                null, List.of()));

        assertThat(outcomes).extracting(Outcome::status)
                .containsExactly(OutcomeStatus.DA_VERIFICARE);
        assertThat(codes(outcomes.get(0))).containsExactly(ErrorCode.SEGNAPOSTO_INESISTENTE);
    }

    @ParameterizedTest(name = "R14: {0}")
    @CsvSource(delimiter = '|', value = {
        "10 AB-123 nelle solite scatole | scatole |",
        "10 pz AB-123 nelle scatole     | scatole |",
        "10 pz AB-123 nelle scatole     | pz      | pz",
        "AB-123 pz 10                   | pz      | pz"
    })
    void r14TheUnitIsNextToTheQuantity(String text, String unit, String expected) {
        Outcome outcome = order(text, new ExtractedLine("AB-123", "AB-123", 10, unit, text, null));

        assertThat(outcome.status()).isEqualTo(OutcomeStatus.VALIDATA);
        assertThat(outcome.json().at("/righe/0/unitaMisura").asText(null)).isEqualTo(expected);
        assertThat(outcome.warnings()).hasSize(expected == null ? 1 : 0);
    }

    @ParameterizedTest
    @CsvSource(value = {"NULL", "' '"}, nullValues = "NULL")
    void r15MissingText(String text) {
        List<Outcome> outcomes = service.validate(request(text), new Interpretation(
                new ExtractedOrder(List.of(line("AB-123", 5, "5 AB-123")), null),
                new ExtractedTicket("Rotto", "Pacco rotto", "4567", null, null), null, null, null));

        assertThat(outcomes).hasSize(2).allSatisfy(outcome -> {
            assertThat(outcome.status()).isEqualTo(OutcomeStatus.NON_RIUSCITA);
            assertThat(codes(outcome)).containsExactly(ErrorCode.TESTO_VUOTO);
        });
    }

    // --- Supporto

    private static RequestData request(String text) {
        return new RequestData("REQ-001", "CLI-001",
                text == null ? null : text.replace("\\n", "\n"));
    }

    private List<Outcome> lines(String text, ExtractedLine... lines) {
        return service.validate(request(text), new Interpretation(
                new ExtractedOrder(List.of(lines), null), null, null, null, List.of()));
    }

    private Outcome order(String text, ExtractedLine line) {
        List<Outcome> outcomes = lines(text, new ExtractedLine(line.itemCode(), line.itemCodeText(),
                line.quantity(), line.unitOfMeasure(), line.sourceText().replace("\\n", "\n"),
                line.description()));
        assertThat(outcomes).hasSize(1);
        return outcomes.get(0);
    }

    private Outcome ticket(String text, ExtractedTicket ticket) {
        List<Outcome> outcomes = service.validate(request(text),
                new Interpretation(null, ticket, null, null, List.of()));
        assertThat(outcomes).hasSize(1);
        return outcomes.get(0);
    }

    private static ExtractedLine line(String code, Integer quantity, String source) {
        return new ExtractedLine(code, code, quantity, null, source, null);
    }

    /** Toglie dai bordi ciò che separa due righe. */
    private static String strip(String source) {
        return source.replaceAll("^[\\s,;-]+|(?:[\\s,;-]|\\be\\b|\\d\\))+$", "");
    }

    private static List<ErrorCode> codes(Outcome outcome) {
        return outcome.errors().stream().map(OutcomeError::code).toList();
    }
}
