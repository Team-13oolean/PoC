package io.app.demo;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.app.shared.Outcome;
import io.app.shared.OutcomeStatus;
import io.app.shared.OutcomeType;

/**
 * Messaggio di prova con il risultato giusto, stabilito da una persona.
 *
 * @param testo testo già anonimizzato, con dati fittizi
 */
record TestMessage(String id, String testo, List<Expected> esiti) {

    /**
     * Esito atteso. I campi hanno i nomi del JSON finale; {@code null} vuol dire che il campo deve
     * essere vuoto.
     *
     * @param righe       solo per gli ordini
     * @param descrizione solo per l'assistenza: la parte essenziale, che la descrizione letta deve
     *                    contenere
     */
    record Expected(OutcomeType tipo, OutcomeStatus stato, List<Line> righe, String indirizzo,
            String riferimentoOrdine, String codiceArticolo, String descrizione) {

        Expected {
            righe = Objects.requireNonNullElse(righe, List.of());
        }
    }

    /** @param descrizione come in {@link Expected} */
    record Line(String codiceArticolo, Integer quantita, String unitaMisura, String descrizione) {
    }

    static List<TestMessage> read(Path file) throws IOException {
        return List.of(new ObjectMapper().readValue(file.toFile(), TestMessage[].class));
    }

    String expected() {
        return join(esiti.stream().map(outcome -> outcome.tipo() + ":" + outcome.stato()));
    }

    /** Gli esiti nella stessa forma di {@link #expected()}: l'ordine non conta. */
    static String describe(List<Outcome> outcomes) {
        return join(outcomes.stream().map(outcome -> outcome.type() == null
                ? outcome.status().name() : outcome.type() + ":" + outcome.status()));
    }

    private static String join(Stream<String> outcomes) {
        return outcomes.sorted().collect(Collectors.joining("+"));
    }
}
