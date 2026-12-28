package io.app.validation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import io.app.shared.ExtractedLine;
import io.app.shared.ExtractedOrder;
import io.app.shared.Interpretation;
import io.app.shared.Outcome;
import io.app.shared.OutcomeStatus;
import io.app.shared.RequestData;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Qualunque parte del messaggio l'LLM indichi come frase d'origine, e qualunque numero del messaggio
 * legga, una quantità sbagliata non deve mai essere {@code VALIDATED}.
 */
class AnyCutTest {

    private static final Pattern NUMBER = Pattern.compile("(?<![-\\w])\\d{1,3}(?!\\w)");
    private static final Pattern PIECE = Pattern.compile("\\S+");

    private final ValidationService service = ConfiguredService.create();

    /** La seconda colonna elenca le sole letture ammesse, es. "AB-123=5"; "-" se nessuna. */
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
        // Un articolo
        "2 scatole da 12 di AB-123                          | -",
        "AB-123 2 scatole da 12 pz                          | -",
        "10 scatole di AB-123 da 5 pezzi                    | -",
        "tra 10 e 15 pezzi di AB-123                        | -",
        "da 10 a 15 pz AB-123                               | -",
        "10 pezzi di AB-123, anzi 20                        | AB-123=20",
        "10 pezzi di AB-123. Anzi, 20 pezzi                 | AB-123=20",
        "10 pezzi di AB-123, no scusa 20                    | -",
        "ordine 88, mandatemi 10 AB-123 entro 3 giorni      | AB-123=10",
        "10 pz AB-123 sconto 15 %, consegna il 12           | AB-123=10",
        "Mandami AB-123 e 5 pezzi di rondelle               | -",
        "5 rondelle e 10 dadi e AB-123                      | -",
        "AB-123 DIN 933 classe 8 10 pz                      | AB-123=10",
        // Più articoli
        "Mandami AB-123 e 5 pezzi di CD-456                 | CD-456=5",
        "Mandami AB-123 e 5 pezzi di CD-456 e 3 di EF-789   | CD-456=5 EF-789=3",
        "5 AB-123, 3 CD-456 e altri 2 EF-789                | AB-123=5 CD-456=3 EF-789=2",
        "5 AB-123 3 CD-456 2 EF-789                         | AB-123=5 CD-456=3 EF-789=2",
        "AB-123 5 CD-456 3 EF-789 2                         | AB-123=5 CD-456=3 EF-789=2",
        "AB-123 5 pz, CD-456 3 pz, EF-789 2 pz              | AB-123=5 CD-456=3 EF-789=2",
        "AB-123, 5 pz, CD-456, 3 pz, EF-789, 2 pz           | AB-123=5 CD-456=3 EF-789=2",
        "AB-123 5 pz CD-456 EF-789 2 pz                     | EF-789=2",
        "5 AB-123 e CD-456 e 2 EF-789                       | AB-123=5 EF-789=2",
        "5 pz AB-123\\n3 pz CD-456\\n2 pz EF-789            | AB-123=5 CD-456=3 EF-789=2",
        "AB-123\\nCD-456\\nEF-789\\n5\\n3\\n2               | -",
        "AB-123\\nCD-456\\n10                              | -",
        "AB-123\\n5\\nCD-456\\n3\\nEF-789\\n2               | -",
        "5 AB-123, anzi 6, e 3 CD-456                       | AB-123=6 CD-456=3",
        "5 AB-123, anzi 6 CD-456                            | CD-456=6",
        "5 AB-123 o 3 CD-456                                | -",
        "2 scatole da 12 di AB-123 e 3 CD-456               | CD-456=3"
    })
    void aWrongQuantityIsNeverValid(String text, String allowed) {
        String message = text.replace("\\n", "\n");
        List<int[]> pieces = PIECE.matcher(message).results()
                .map(match -> new int[] {match.start(), match.end()}).toList();
        List<String> expected = allowed.equals("-") ? List.of() : List.of(allowed.split(" "));
        List<String> wrong = new ArrayList<>();
        Set<String> right = new TreeSet<>();
        for (String code : codes(message)) {
            for (String number : NUMBER.matcher(message).results().map(m -> m.group()).toList()) {
                String reading = code + "=" + number;
                for (int from = 0; from < pieces.size(); from++) {
                    for (int to = from; to < pieces.size(); to++) {
                        String source = message.substring(pieces.get(from)[0], pieces.get(to)[1]);
                        if (isValid(message, code, Integer.valueOf(number), source)) {
                            if (expected.contains(reading)) {
                                right.add(reading);
                            } else {
                                wrong.add(reading + " da \"" + source + "\"");
                            }
                        }
                    }
                }
            }
        }
        assertThat(wrong).isEmpty();
        assertThat(right).containsExactlyInAnyOrderElementsOf(expected);
    }

    private static List<String> codes(String message) {
        return Stream.of("AB-123", "CD-456", "EF-789").filter(message::contains).toList();
    }

    /** Le altre righe sono assenti o lette bene: una riga sbagliata non deve appoggiarsi a loro. */
    private boolean isValid(String message, String code, Integer quantity, String source) {
        ExtractedLine line = new ExtractedLine(code, code, quantity, null, source, null);
        List<ExtractedLine> all = new ArrayList<>(List.of(line));
        codes(message).stream().filter(other -> !other.equals(code))
                .forEach(other -> all.add(new ExtractedLine(other, other, null, null, other, null)));
        return isValid(message, code, List.of(line)) || isValid(message, code, all);
    }

    private boolean isValid(String message, String code, List<ExtractedLine> lines) {
        Map<String, OutcomeStatus> result = new TreeMap<>();
        for (Outcome outcome : service.validate(new RequestData("REQ-001", "CLI-001", message),
                new Interpretation(new ExtractedOrder(lines, null), null, null, null, List.of()))) {
            if (outcome.json() != null) {
                outcome.json().get("righe").forEach(row ->
                        result.put(row.get("codiceArticolo").asText(), outcome.status()));
            }
        }
        return result.get(code) == OutcomeStatus.VALIDATED;
    }
}
