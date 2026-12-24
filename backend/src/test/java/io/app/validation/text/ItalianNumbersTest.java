package io.app.validation.text;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ItalianNumbersTest {

    @ParameterizedTest
    @CsvSource({
        "zero, 0", "uno, 1", "dieci, 10", "diciassette, 17", "venti, 20", "ventuno, 21",
        "ventun, 21", "ventitré, 23", "ventitre, 23", "VENTITRÈ, 23", "ventotto, 28",
        "novantanove, 99", "cento, 100", "centouno, 101", "centotto, 108", "centootto, 108",
        "centottanta, 180", "centoventitré, 123", "duecento cinquanta, 250", "due cento, 200",
        "novecentonovantanove, 999", "mille, 1000", "milleduecento, 1200", "duemila, 2000",
        "due mila cinquecento, 2500", "centomila, 100000"
    })
    void readsNumbers(String words, int expected) {
        assertThat(ItalianNumbers.parse(words)).hasValue(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "un", "una", "viti", "uno due tre", "decina", "duemille", "unmila",
        "ventidieci", "centozero"})
    void rejectsAnythingElse(String words) {
        assertThat(ItalianNumbers.parse(words)).isEmpty();
    }
}
