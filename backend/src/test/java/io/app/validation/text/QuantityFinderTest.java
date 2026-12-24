package io.app.validation.text;

import static org.assertj.core.api.Assertions.assertThat;

import io.app.shared.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Tabella "Quantità" delle regole, più i casi limite. */
class QuantityFinderTest {

    private final Quantities finder = new Quantities();

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        // Tabella delle regole
        "10 AB-123                             | 10",
        "10 pz AB-123                          | 10",
        "1.000 AB-123                          | 1000",
        "dieci AB-123                          | 10",
        "ventitré pezzi di AB-123              | 23",
        "ventitre pezzi di AB-123              | 23",
        "duecento cinquanta AB-123             | 250",
        "AB-123 Vite M8x40 10 pz 2,50          | 10",
        "10 pezzi di AB-123, anzi 20           | 20",
        // Decimali a zero
        "10,00 pz AB-123                       | 10",
        "10,0 pz AB-123                        | 10",
        "10.00 pz AB-123                       | 10",
        "1.000,00 pz AB-123                    | 1000",
        "AB-123 10,00 pz 2,50                  | 10",
        // Codice, unità e articoli
        "10pz di AB-123                        | 10",
        "AB-123 x10                            | 10",
        "AB-123 qta 10                         | 10",
        "un pezzo di AB-123                    | 1",
        "mandami un AB-123                     | 1",
        "vorrei fare un ordine di 10 AB-123    | 10",
        "10 m di AB-123                        | 10",
        // Misure
        "AB-123 vite 8x40 10 pz                | 10",
        "AB-123 vite 5 x 50 mm 10 pz           | 10",
        "AB-123 tondo 12 mm 10 pz              | 10",
        "AB-123 tondo dodici millimetri 10 pz  | 10",
        // Prezzi
        "AB-123 € 2,50 10 pz                   | 10",
        "10 AB-123 a due euro                  | 10",
        "AB-123 10 € 2,50                      | 10",
        "AB-123 10 pz 1.234,50                 | 10",
        // Date e segnaposto
        "10 AB-123 entro il 12/01/2027         | 10",
        "10 AB-123 entro il 12/01              | 10",
        "10 AB-123 entro il 12 gennaio 2027    | 10",
        "10 AB-123 a [INDIRIZZO_1]             | 10",
        // Tempi di consegna e ringraziamenti
        "10 AB-123 entro 3 giorni              | 10",
        "10 AB-123 grazie mille                | 10",
        "mille AB-123                          | 1000"
    })
    void findsTheOnlyPossibleQuantity(String text, int expected) {
        assertThat(finder.find(text, "AB-123")).isEqualTo(Reading.valid(expected));
    }

    @Test
    void theCodeCanBeSpelledOut() {
        assertThat(finder.find("vorrei dieci pezzi di a b centoventitré", "a b centoventitré"))
                .isEqualTo(Reading.valid(10));
    }

    @ParameterizedTest
    @ValueSource(strings = {"una decina di AB-123", "qualche AB-123", "10-15 AB-123",
        "tre o quattro AB-123", "circa 10 AB-123", "10/12 pezzi di AB-123", "40/50 AB-123",
        "10 pezzi di AB-123, anzi no", "10 pezzi di AB-123, anzi una ventina"})
    void uncertainQuantities(String text) {
        assertError(text, ErrorCode.QUANTITA_INCERTA);
    }

    @ParameterizedTest
    @ValueSource(strings = {"2 scatole da 12 di AB-123", "una scatola da 12 di AB-123",
        "5 AB-123 e 3 CD-456", "10 AB-123, no scusa 20", "10 pezzi di AB-123, anzi 2 scatole da 12",
        "10 € 5 pz AB-123", "1 AB-123 10 pz"})
    void ambiguousQuantities(String text) {
        assertError(text, ErrorCode.QUANTITA_AMBIGUA);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0 pezzi di AB-123", "zero pezzi di AB-123", "-5 pezzi di AB-123",
        "meno cinque pezzi di AB-123", "1,5 pz di AB-123", "1,50 pz di AB-123", "10,05 pz di AB-123",
        "0,00 pz di AB-123", "10,000 pz di AB-123", "1/2 AB-123",
        "mezzo AB-123", "3 1/2 pz di AB-123", "99999999999 AB-123"})
    void quantitiesThatAreNotPositiveIntegers(String text) {
        assertError(text, ErrorCode.QUANTITA_NON_INTERA_POSITIVA);
    }

    @ParameterizedTest
    @ValueSource(strings = {"mandatemi AB-123", "AB-123 vite M8x40", "AB-123 a 2,50", "AB-123 a 10,00",
        "AB-123 entro il 12 gennaio", "AB-123 oppure CD-456"})
    void missingQuantity(String text) {
        assertError(text, ErrorCode.QUANTITA_ASSENTE);
    }

    @Test
    void missingText() {
        assertThat(finder.find(null, null)).isEqualTo(Reading.invalid(ErrorCode.QUANTITA_ASSENTE));
    }

    @Test
    void worksWithoutACode() {
        assertThat(finder.find("10 viti lunghe", null)).isEqualTo(Reading.valid(10));
    }

    @Test
    void theQuantityFromTheLlmMustMatch() {
        assertThat(finder.find("dieci AB-123", "AB-123")
                .confirm(100, ErrorCode.QUANTITA_DISCORDANTE))
                .isEqualTo(Reading.invalid(ErrorCode.QUANTITA_DISCORDANTE));
    }

    private void assertError(String text, ErrorCode expected) {
        assertThat(finder.find(text, "AB-123")).isEqualTo(Reading.invalid(expected));
    }
}
