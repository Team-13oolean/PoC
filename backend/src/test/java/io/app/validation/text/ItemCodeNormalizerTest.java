package io.app.validation.text;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.regex.Pattern;

import io.app.shared.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Tabella "Codici articolo" delle regole, più i casi limite. */
class ItemCodeNormalizerTest {

    private final ItemCodeNormalizer normalizer =
            new ItemCodeNormalizer(Pattern.compile("^([A-Z]{2})([0-9]{3})$"), "$1-$2");

    @ParameterizedTest
    @ValueSource(strings = {"AB-123", "ab 123", "AB123", "a b centoventitré", "ab uno due tre",
        "ab cento venti tre", "a b 1 2 3", "AB.123", "AB–123"})
    void convertsToTheExpectedFormat(String fragment) {
        assertThat(read(fragment)).isEqualTo(Reading.valid("AB-123"));
    }

    @Test
    void keepsLeadingZeros() {
        assertThat(read("ab zero uno due")).isEqualTo(Reading.valid("AB-012"));
    }

    @Test
    void lettersThatLookLikeAnArticleStayLetters() {
        assertThat(read("UN-123")).isEqualTo(Reading.valid("UN-123"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"AB-12", "XYZ-99999", "AB-1234", "123", "viti lunghe", "AB+123", "--"})
    void rejectsOtherFormats(String fragment) {
        assertThat(read(fragment)).isEqualTo(Reading.invalid(ErrorCode.CODICE_FUORI_FORMATO));
    }

    @Test
    void severalCompatibleCodesAreAmbiguous() {
        var variableLength = new ItemCodeNormalizer(Pattern.compile("^([A-Z]{2})([0-9]{3,4})$"), "$1-$2");

        // 123 oppure 1203
        assertThat(variableLength.read("ab cento venti tre", "ab cento venti tre"))
                .isEqualTo(Reading.invalid(ErrorCode.CODICE_AMBIGUO));
    }

    @Test
    void aCodeFoundOnlyByForcingTheReadingIsAmbiguous() {
        // Si legge AB-23: AB-203 sarebbe un'ipotesi
        assertThat(read("ab venti tre")).isEqualTo(Reading.invalid(ErrorCode.CODICE_AMBIGUO));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "CD-999 | 10 pezzi di AB-123",
        "AB-123 | 10 pezzi di AB-1234",
        "''     | 10 pezzi di AB-123"
    })
    void aFragmentThatIsNotInTheTextIsMissing(String fragment, String text) {
        assertThat(normalizer.read(fragment, text))
                .isEqualTo(Reading.invalid(ErrorCode.CODICE_ASSENTE));
    }

    @Test
    void theCodeFromTheLlmMustMatch() {
        Reading<String> reading = read("ab 123");

        assertThat(reading.confirm("AB-123", ErrorCode.CODICE_DISCORDANTE).isValid()).isTrue();
        assertThat(reading.confirm("AB-124", ErrorCode.CODICE_DISCORDANTE))
                .isEqualTo(Reading.invalid(ErrorCode.CODICE_DISCORDANTE));
        assertThat(reading.confirm(null, ErrorCode.CODICE_DISCORDANTE).isValid()).isFalse();
    }

    private Reading<String> read(String fragment) {
        return normalizer.read(fragment, "vorrei " + fragment + " grazie");
    }
}
