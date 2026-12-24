package io.app.validation.text;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TextSearchTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "Mi servono 10  pezzi di AB-123 | mi servono 10 pezzi",
        "10 pezzi di AB-123.            | AB-123",
        "da spedire a [INDIRIZZO_1]     | [INDIRIZZO_1]",
        "problema con l'ordine n.4567   | 4567",
        "ordine 4567, arrivato rotto    | 4567",
        "10pz di AB-123                 | pz"
    })
    void findsWholeValues(String text, String phrase) {
        assertThat(TextSearch.contains(text, phrase)).isTrue();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "Il pezzo AB-123 è rotto    | 123",
        "10 pezzi di AB-1234        | AB-123",
        "10 pezzi di AB-123/45      | AB-123",
        "15 pezzi di AB-123         | 5 pezzi",
        "1.500 pezzi di AB-123      | 500 pezzi",
        "10-15 pezzi di AB-123      | 15 pezzi",
        "-5 pezzi di AB-123         | 5 pezzi",
        "2,5 kg di AB-123           | 5 kg",
        "da spedire a [INDIRIZZO_1] | [INDIRIZZO_2]",
        "scatole di viti            | scatola"
    })
    void ignoresPartsOfOtherValues(String text, String phrase) {
        assertThat(TextSearch.contains(text, phrase)).isFalse();
    }

    @Test
    void findsAWholeValueAfterAPartialOne() {
        assertThat(TextSearch.contains("AB-123, ordine 123", "123")).isTrue();
    }

    @Test
    void missingValuesAreNeverFound() {
        assertThat(TextSearch.contains("testo", null)).isFalse();
        assertThat(TextSearch.contains("testo", "  ")).isFalse();
        assertThat(TextSearch.contains(null, "testo")).isFalse();
    }

    @Test
    void composedAndDecomposedAccentsAreEqual() {
        assertThat(TextSearch.contains("ventitre\u0301 pezzi", "ventitr\u00e9")).isTrue();
    }
}
