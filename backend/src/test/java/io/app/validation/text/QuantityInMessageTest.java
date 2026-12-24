package io.app.validation.text;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Frasi d'origine tagliate male dall'LLM, e frasi corrette da non penalizzare. */
class QuantityInMessageTest {

    private final Quantities context = new Quantities();

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "2 scatole da 12 di AB-123              | 12 di AB-123",
        "2 scatole da 12 di AB-123              | da 12 di AB-123",
        "due scatole grandi da 12 di AB-123     | 12 di AB-123",
        "2 scatole da\\n12 di AB-123            | 12 di AB-123",
        "2 conf. da 12 di AB-123                | 12 di AB-123",
        "AB-123 2 scatole da 12                 | AB-123 2 scatole",
        "da 10 a 15 AB-123                      | 15 AB-123",
        "tre o quattro AB-123                   | quattro AB-123",
        "circa 10 AB-123                        | 10 AB-123",
        "meno 10 AB-123                         | 10 AB-123",
        "10 pezzi di AB-123, anzi 20            | 10 pezzi di AB-123",
        "10 pezzi di AB-123. Anzi, 20.          | 10 pezzi di AB-123",
        "10 pezzi di AB-123 grazie, anzi 20     | 10 pezzi di AB-123",
        "10 AB-123 no scusa 20                  | 10 AB-123",
        "10 AB-123 o 15                         | 10 AB-123",
        "ordine 2 scatole da 12 di AB-123       | 12 di AB-123"
    })
    void anotherQuantityNearbyMakesTheLineDoubtful(String text, String source) {
        assertThat(isClear(text, source)).isFalse();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "Buongiorno, mi servono 10 AB-123, grazie mille       | 10 AB-123",
        "10 AB-123 da consegnare entro il 12 gennaio 2027     | 10 AB-123",
        "10 AB-123 entro 3 giorni                             | 10 AB-123",
        "10 AB-123 da spedire a [INDIRIZZO_1]                 | 10 AB-123",
        "Mandatemi 5 AB-123. L'ordine 4567 è arrivato rotto   | 5 AB-123",
        "mandatemi 5 AB-123 l'ordine 4567 è arrivato rotto    | 5 AB-123",
        "Come da preventivo n. 88 mandatemi 5 AB-123          | 5 AB-123",
        "Riferimento 88\\n5 AB-123                            | 5 AB-123",
        "1) 5 AB-123                                          | 5 AB-123",
        "10 pezzi, anzi 20 AB-123                             | 20 AB-123",
        "AB-123 10 pz € 2,50                                  | AB-123 10 pz"
    })
    void ordinaryTextIsClear(String text, String source) {
        assertThat(isClear(text, source)).isTrue();
    }

    @Test
    void otherOrderLinesAreNotDoubts() {
        String text = "5 AB-123, 3 CD-456 e altri 2 EF-789";

        assertThat(context.isClear(text, "5 AB-123", List.of("3 CD-456", "altri 2 EF-789"))).isTrue();
        assertThat(context.isClear(text, "3 CD-456", List.of("5 AB-123", "altri 2 EF-789"))).isTrue();
        // Senza le altre righe quei numeri non hanno una spiegazione
        assertThat(isClear(text, "3 CD-456")).isFalse();
    }

    @Test
    void aCorrectionInTheNextLineCountsToo() {
        String text = "10 pezzi di AB-123, anzi 20 pezzi di AB-123";

        assertThat(context.isClear(text, "10 pezzi di AB-123", List.of("20 pezzi di AB-123")))
                .isFalse();
        assertThat(context.isClear(text, "20 pezzi di AB-123", List.of("10 pezzi di AB-123")))
                .isTrue();
    }

    private boolean isClear(String text, String source) {
        return context.isClear(text.replace("\\n", "\n"), source, List.of());
    }
}
