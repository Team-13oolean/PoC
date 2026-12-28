package io.app.demo;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import io.app.interpretation.AiProperties;
import io.app.interpretation.InterpretationService;
import io.app.interpretation.LlmCall;
import io.app.shared.Outcome;
import io.app.shared.RequestData;
import io.app.validation.ValidationService;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.annotation.ComponentScan;

/**
 * Prova il flusso completo con il modello indicato nella configurazione. Di solito si avvia con
 * {@code scripts/prova-modelli.sh}, che la ripete per ogni modello.
 *
 * <p>Argomenti: {@code --testo=...} elabora un solo messaggio e stampa gli esiti. In alternativa
 * {@code --messaggi=file.json --cartella=...} elabora un elenco di messaggi e salva le misure, con
 * {@code --ripetizioni}, {@code --richieste-insieme}, {@code --prova}, {@code --versione} e
 * {@code --hardware} facoltativi. Valgono anche le proprietà dell'applicazione, per esempio
 * {@code --app.ai.model-name}.
 */
public final class ModelTrial {

    private static final ObjectWriter JSON = new ObjectMapper().writerWithDefaultPrettyPrinter();
    /** Il core non c'è ancora: l'ID del cliente è fittizio. */
    private static final String CUSTOMER = "CLI-001";
    /** Fa caricare il modello e leggere tutte le istruzioni prima di misurare. */
    private static final String WARM_UP =
            "Mandateci 2 pezzi di WX-901. La merce dell'ordine 3310 è arrivata rotta";

    /** Solo i due moduli da provare, senza il resto dell'applicazione. */
    @ComponentScan({"io.app.interpretation", "io.app.validation"})
    static class Modules {
    }

    private final MessageFlow flow;
    private final AiProperties ai;
    private final ApplicationArguments options;

    private ModelTrial(MessageFlow flow, AiProperties ai, ApplicationArguments options) {
        this.flow = flow;
        this.ai = ai;
        this.options = options;
    }

    public static void main(String[] args) throws Exception {
        try (var context = new SpringApplicationBuilder(Modules.class)
                .web(WebApplicationType.NONE).run(args)) {
            var flow = new MessageFlow(context.getBean(InterpretationService.class),
                    context.getBean(ValidationService.class));
            var trial = new ModelTrial(flow, context.getBean(AiProperties.class),
                    new DefaultApplicationArguments(args));
            if (trial.options.containsOption("testo")) {
                trial.printOne(trial.option("testo", null));
            } else {
                trial.measure();
            }
        }
    }

    private void printOne(String text) throws JsonProcessingException {
        System.out.println(JSON.writeValueAsString(
                flow.process(new RequestData("REQ-001", CUSTOMER, text), call -> { })));
    }

    private void measure() throws Exception {
        List<TestMessage> messages = TestMessage.read(Path.of(option("messaggi", null)));
        Path folder = Path.of(option("cartella", null));
        int repetitions = Integer.parseInt(option("ripetizioni", "3"));
        int together = Integer.parseInt(option("richieste-insieme", "1"));

        long firstCallMs = warmUp();
        List<MessageRun> runs = new ArrayList<>();
        long start = System.nanoTime();
        try (var threads = Executors.newFixedThreadPool(together)) {
            // Una ripetizione di tutti i messaggi alla volta: lo stesso messaggio due volte di fila
            // sarebbe più veloce, perché il server ricorda l'ultimo testo letto
            for (int i = 1; i <= repetitions; i++) {
                int repetition = i;
                List<Future<MessageRun>> pending = messages.stream()
                        .map(message -> threads.submit(() -> run(message, repetition))).toList();
                for (Future<MessageRun> run : pending) {
                    runs.add(run.get());
                }
            }
        }
        long elapsedMs = millisSince(start);

        for (MessageRun run : runs) {
            print(run);
        }
        Map<String, Object> context = context(together);
        Map<String, Object> summary = Summary.columns(runs, firstCallMs, elapsedMs);
        CsvFile.append(folder.resolve("esecuzioni.csv"),
                runs.stream().map(run -> join(context, run.columns())).toList());
        CsvFile.append(folder.resolve("riepilogo.csv"), List.of(join(context, summary)));
        System.out.println("RIEPILOGO " + ai.modelName() + " " + summary);
    }

    /** @return durata della prima chiamata, che comprende il caricamento del modello */
    private long warmUp() {
        List<LlmCall> calls = new ArrayList<>();
        List<Outcome> outcomes =
                flow.process(new RequestData("PROVA", CUSTOMER, WARM_UP), calls::add);
        if (calls.stream().allMatch(LlmCall::failed)) {
            throw new IllegalStateException("Il modello " + ai.modelName() + " non risponde: "
                    + outcomes.getFirst().errors().getFirst().message());
        }
        return calls.getFirst().durationMs();
    }

    private MessageRun run(TestMessage message, int repetition) {
        List<LlmCall> calls = new ArrayList<>();
        long start = System.nanoTime();
        List<Outcome> outcomes =
                flow.process(new RequestData(message.id(), CUSTOMER, message.testo()), calls::add);
        return new MessageRun(message, repetition, outcomes, calls, millisSince(start));
    }

    private static void print(MessageRun run) throws JsonProcessingException {
        List<String> differences = run.quality().differences();
        System.out.printf("%n%s %s, ripetizione %d: %s%nattesi %s, ottenuti %s%n%s%s%n",
                run.quality().wrongValidated() > 0 ? "[VALIDATO SBAGLIATO]"
                        : run.hasExpectedOutcomes() && differences.isEmpty() ? "[OK]" : "[DIVERSO]",
                run.message().id(), run.repetition(), run.message().testo(),
                run.message().expected(),
                TestMessage.describe(run.outcomes()),
                differences.stream().map(difference -> "  - " + difference + "\n")
                        .collect(Collectors.joining()),
                JSON.writeValueAsString(run.outcomes()));
    }

    /** Colonne uguali nei due file, per sapere in quali condizioni è stata fatta la prova. */
    private Map<String, Object> context(int together) {
        Map<String, Object> columns = new LinkedHashMap<>();
        columns.put("prova", option("prova", "flusso"));
        columns.put("data",
                LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        columns.put("versione_codice", option("versione", "non indicata"));
        columns.put("hardware", option("hardware", "non indicato"));
        columns.put("modello", ai.modelName());
        columns.put("variante", "2-3 chiamate");
        columns.put("richieste_insieme", together);
        columns.put("chiamate_insieme", ai.maxConcurrentCalls());
        return columns;
    }

    private static Map<String, Object> join(Map<String, Object> first, Map<String, Object> second) {
        Map<String, Object> all = new LinkedHashMap<>(first);
        all.putAll(second);
        return all;
    }

    private String option(String name, String defaultValue) {
        List<String> values = options.getOptionValues(name);
        if (values != null && !values.isEmpty()) {
            return values.getFirst();
        }
        if (defaultValue == null) {
            throw new IllegalArgumentException("Manca l'argomento --" + name);
        }
        return defaultValue;
    }

    private static long millisSince(long start) {
        return (System.nanoTime() - start) / 1_000_000;
    }
}
