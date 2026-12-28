package io.app.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import io.app.interpretation.llm.FakeModelServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** Prova di un modello dall'inizio ai file CSV, con un server finto. */
@ExtendWith(OutputCaptureExtension.class)
class ModelTrialTest {

    private static final String ORDER_ONLY =
            "{\"intents\":[\"ORDER\"],\"otherReason\":null,\"unhandledPart\":null}";
    private static final String OTHER =
            "{\"intents\":[\"OTHER\"],\"otherReason\":\"Saluti\",\"unhandledPart\":null}";
    private static final String AN_ORDER = """
            {"lines":[{"sourceText":"10 pezzi di AB-123","itemCodeText":"AB-123","itemCode":"AB-123",
            "quantity":10,"unitOfMeasure":"pezzi","description":null}],"shippingAddress":null}""";

    @TempDir
    private Path folder;
    private Path messages;
    private final FakeModelServer server = new FakeModelServer();

    @BeforeEach
    void writeMessages() throws Exception {
        messages = Files.writeString(folder.resolve("messaggi.json"), """
                [{"id":"A","testo":"Mi servono 10 pezzi di AB-123","esiti":[
                   {"tipo":"ORDER","stato":"VALIDATED","righe":[
                     {"codiceArticolo":"AB-123","quantita":10,"unitaMisura":"pezzi"}]}]},
                 {"id":"B","testo":"Mandatemi 5 CD-456","esiti":[
                   {"tipo":"ORDER","stato":"VALIDATED","righe":[
                     {"codiceArticolo":"CD-456","quantita":5}]}]}]""");
    }

    @AfterEach
    void stopServer() {
        server.close();
    }

    @Test
    void savesOneRowPerMessageAndASummary(CapturedOutput output) throws Exception {
        answerOneTrial();

        run("--ripetizioni=2", "--hardware=GPU \"X\"; 12 GB");

        List<String> runs = Files.readAllLines(folder.resolve("esecuzioni.csv"));
        assertThat(runs).hasSize(5);
        assertThat(column(runs, "messaggio")).containsExactly("A", "B", "A", "B");
        assertThat(column(runs, "ripetizione")).containsExactly("1", "1", "2", "2");
        assertThat(column(runs, "stati_ottenuti")).containsExactly(
                "ORDER:VALIDATED", "OTHER:NEEDS_REVIEW", "ORDER:VALIDATED", "OTHER:NEEDS_REVIEW");
        assertThat(column(runs, "chiamate")).containsExactly("2", "1", "2", "1");
        assertThat(column(runs, "campi_corretti")).containsExactly("5", "0", "5", "0");
        assertThat(column(runs, "corretti_non_validati")).containsExactly("0", "1", "0", "1");
        assertThat(String.join("", runs)).doesNotContain("Mi servono")
                .contains(";\"GPU \"\"X\"\"; 12 GB\";");

        List<String> summary = Files.readAllLines(folder.resolve("riepilogo.csv"));
        assertThat(summary).hasSize(2);
        assertThat(column(summary, "modello")).containsExactly("modello-finto");
        assertThat(column(summary, "messaggi")).containsExactly("4");
        assertThat(column(summary, "stati_corretti")).containsExactly("2");
        assertThat(column(summary, "errori_tecnici")).containsExactly("0");
        assertThat(column(summary, "campi_corretti")).containsExactly("10");
        assertThat(column(summary, "campi_totali")).containsExactly("20");
        assertThat(column(summary, "validati_sbagliati")).containsExactly("0");
        assertThat(column(summary, "corretti_non_validati")).containsExactly("2");
        assertThat(column(summary, "chiamate")).containsExactly("6");
        assertThat(output).contains("[OK] A, ripetizione 1", "[DIVERSO] B, ripetizione 2");
    }

    @Test
    void laterTrialsAreAppended() throws Exception {
        answerOneTrial();
        run("--ripetizioni=2");
        answerOneTrial();
        run("--ripetizioni=2");

        assertThat(folder.resolve("esecuzioni.csv")).content().containsOnlyOnce("stati_attesi");
        assertThat(Files.readAllLines(folder.resolve("esecuzioni.csv"))).hasSize(9);
        assertThat(Files.readAllLines(folder.resolve("riepilogo.csv"))).hasSize(3);
    }

    @Test
    void fileWithOtherColumnsIsNotTouched() throws Exception {
        Path old = Files.writeString(folder.resolve("esecuzioni.csv"), "altre;colonne\n1;2\n");
        answerOneTrial();

        assertThatThrownBy(() -> run("--ripetizioni=2")).hasMessageContaining("colonne diverse");

        assertThat(old).hasContent("altre;colonne\n1;2\n");
    }

    @Test
    void modelThatDoesNotAnswerLeavesNoRows() {
        assertThatThrownBy(() -> run()).hasMessageContaining("modello-finto non risponde");

        assertThat(folder.resolve("riepilogo.csv")).doesNotExist();
    }

    @Test
    void singleMessageIsPrinted(CapturedOutput output) throws Exception {
        server.answers(ORDER_ONLY).answers(AN_ORDER);

        ModelTrial.main(new String[] {"--app.ai.base-url=" + server.baseUrl(),
                "--testo=Mi servono 10 pezzi di AB-123"});

        assertThat(output).contains("\"status\" : \"VALIDATED\"", "\"codiceArticolo\" : \"AB-123\"");
    }

    /** Messaggio iniziale, poi due ripetizioni: A è letto bene, B è scambiato per altro. */
    private void answerOneTrial() {
        server.answers(OTHER);
        for (int i = 0; i < 2; i++) {
            server.answers(ORDER_ONLY).answers(AN_ORDER).answers(OTHER);
        }
    }

    private void run(String... more) throws Exception {
        ModelTrial.main(Stream.concat(Stream.of("--app.ai.base-url=" + server.baseUrl(),
                "--app.ai.model-name=modello-finto", "--messaggi=" + messages,
                "--cartella=" + folder), Arrays.stream(more)).toArray(String[]::new));
    }

    private static List<String> column(List<String> lines, String name) {
        int index = List.of(lines.getFirst().split(";")).indexOf(name);
        // I valori con ";" stanno prima di queste colonne: si conta dal fondo
        int fromEnd = lines.getFirst().split(";").length - index;
        return lines.stream().skip(1).map(line -> line.split(";", -1))
                .map(values -> values[values.length - fromEnd]).toList();
    }
}
