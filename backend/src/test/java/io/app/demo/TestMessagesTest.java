package io.app.demo;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import io.app.shared.OutcomeStatus;
import io.app.shared.OutcomeType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** I messaggi di prova in samples/interpretazione: un valore atteso sbagliato falsa le misure. */
class TestMessagesTest {

    private static final Path FOLDER = Path.of("../samples/interpretazione");
    private static final Pattern ITEM_CODE = Pattern.compile("[A-Z]{2}-[0-9]{3}");

    static List<TestMessage> messages() throws IOException {
        try (Stream<Path> files = Files.list(FOLDER)) {
            return files.filter(file -> file.toString().endsWith(".json")).sorted()
                    .flatMap(file -> read(file).stream()).toList();
        }
    }

    @Test
    void identifiersAreUnique() throws IOException {
        assertThat(messages()).extracting(TestMessage::id).doesNotHaveDuplicates()
                .hasSizeGreaterThan(20);
    }

    /** I codici si controllano solo nella forma: nei vocali sono scritti a parole. */
    @ParameterizedTest
    @MethodSource("messages")
    void expectedValuesAreInTheText(TestMessage message) {
        assertThat(message.esiti()).isNotEmpty().allSatisfy(expected -> {
            assertInText(message, expected.indirizzo(), expected.riferimentoOrdine(),
                    expected.descrizione());
            assertItemCode(expected.codiceArticolo());
            assertThat(expected.righe().isEmpty()).isEqualTo(expected.tipo() != OutcomeType.ORDER);
            assertThat(expected.righe()).allSatisfy(line -> {
                assertInText(message, line.unitaMisura(), line.descrizione());
                assertItemCode(line.codiceArticolo());
                if (expected.stato() == OutcomeStatus.VALIDATED) {
                    assertThat(line).extracting("codiceArticolo", "quantita").doesNotContainNull();
                }
            });
            if (expected.tipo() == OutcomeType.SUPPORT) {
                assertThat(expected.descrizione()).isNotNull();
                assertThat(expected.stato() == OutcomeStatus.VALIDATED)
                        .isEqualTo(expected.riferimentoOrdine() != null);
            }
        });
    }

    private static void assertInText(TestMessage message, String... values) {
        assertThat(Stream.of(values).filter(Objects::nonNull))
                .allSatisfy(value -> assertThat(message.testo()).contains(value));
    }

    private static void assertItemCode(String code) {
        if (code != null) {
            assertThat(code).matches(ITEM_CODE);
        }
    }

    private static List<TestMessage> read(Path file) {
        try {
            return TestMessage.read(file);
        } catch (IOException e) {
            throw new IllegalStateException("File non leggibile: " + file, e);
        }
    }
}
