package io.app.demo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import io.app.shared.Outcome;
import io.app.shared.OutcomeStatus;
import io.app.shared.OutcomeType;
import io.app.validation.text.TextSearch;

/**
 * Confronto tra gli esiti di un messaggio e quelli attesi.
 *
 * @param correctFields       campi attesi che nel JSON hanno il valore giusto, anche se vuoto
 * @param totalFields         campi attesi
 * @param wrongValidated      esiti {@code VALIDATED} con un dato sbagliato: l'errore più grave
 * @param correctNotValidated esiti che dovevano essere {@code VALIDATED} e non lo sono, o solo in parte
 * @param differences         che cosa non coincide, per chi legge
 */
record Quality(int correctFields, int totalFields, int wrongValidated, int correctNotValidated,
        List<String> differences) {

    /** Riga d'ordine letta, con l'esito in cui si trova. */
    private record ActualLine(JsonNode json, Outcome order) {
    }

    static Quality of(TestMessage message, List<Outcome> outcomes) {
        return new Comparison(message, outcomes).result();
    }

    private static final class Comparison {

        private final TestMessage message;
        private final List<Outcome> outcomes;
        private final List<String> differences = new ArrayList<>();
        /** Per identità: due esiti uguali restano distinti. */
        private final Set<Outcome> wrong = Collections.newSetFromMap(new IdentityHashMap<>());
        private int correct;
        private int total;
        private int notValidated;

        Comparison(TestMessage message, List<Outcome> outcomes) {
            this.message = message;
            this.outcomes = outcomes;
        }

        Quality result() {
            compareOrders();
            compareTicket();
            return new Quality(correct, total, wrong.size(), notValidated,
                    List.copyOf(differences));
        }

        private void compareOrders() {
            List<TestMessage.Expected> expectedOrders = expected(OutcomeType.ORDER);
            List<Outcome> orders = actual(OutcomeType.ORDER);
            List<TestMessage.Line> expectedLines =
                    expectedOrders.stream().flatMap(order -> order.righe().stream()).toList();
            List<ActualLine> actualLines = new ArrayList<>();
            for (Outcome order : orders) {
                if (order.json() != null) {
                    order.json().path("righe")
                            .forEach(line -> actualLines.add(new ActualLine(line, order)));
                }
            }
            Map<TestMessage.Line, ActualLine> pairs = pair(expectedLines, actualLines);

            for (TestMessage.Line line : expectedLines) {
                compareLine(line, pairs.get(line));
            }
            if (!expectedLines.isEmpty()) {
                compareAddress(expectedOrders.getFirst().indirizzo(), orders);
            }

            // Una riga scartata senza dati utili non è persa: è segnalata da un ordine FAILED
            boolean lost = pairs.size() < expectedLines.size()
                    && orders.stream().noneMatch(order -> order.status() == OutcomeStatus.FAILED);
            Set<ActualLine> paired = Collections.newSetFromMap(new IdentityHashMap<>());
            paired.addAll(pairs.values());
            for (Outcome order : validated(orders)) {
                boolean invented = actualLines.stream().anyMatch(line -> line.order() == order
                        && !paired.contains(line));
                boolean different = pairs.entrySet().stream().anyMatch(pair ->
                        pair.getValue().order() == order && !sameData(pair.getKey(), pair.getValue()));
                if (lost || invented || different) {
                    wrong.add(order);
                }
                if (invented) {
                    differences.add("ordine VALIDATED con una riga non attesa");
                }
            }
            for (TestMessage.Expected order : expectedOrders) {
                if (order.stato() == OutcomeStatus.VALIDATED && order.righe().stream()
                        .map(pairs::get).anyMatch(line -> line == null
                                || line.order().status() != OutcomeStatus.VALIDATED)) {
                    notValidated++;
                }
            }
        }

        private void compareLine(TestMessage.Line expected, ActualLine actual) {
            String name = "riga " + Objects.requireNonNullElse(
                    expected.codiceArticolo(), expected.descrizione());
            if (actual == null) {
                total += 4;
                differences.add(name + ": non trovata");
                return;
            }
            JsonNode json = actual.json();
            check(name + ", codice", expected.codiceArticolo(), text(json, "codiceArticolo"));
            check(name + ", quantità", expected.quantita(), quantity(json));
            check(name + ", unità", expected.unitaMisura(), text(json, "unitaMisura"));
            checkDescription(name + ", descrizione", expected.descrizione(),
                    text(json, "descrizione"));
        }

        private void compareAddress(String expected, List<Outcome> orders) {
            List<Outcome> withJson = orders.stream().filter(order -> order.json() != null).toList();
            String actual = withJson.isEmpty() ? null
                    : text(withJson.getFirst().json().path("spedizione"), "indirizzo");
            if (withJson.isEmpty()) {
                total++;
            } else if (!check("indirizzo", expected, actual)) {
                wrong.addAll(validated(orders));
            }
        }

        private void compareTicket() {
            List<Outcome> tickets = actual(OutcomeType.SUPPORT);
            if (expected(OutcomeType.SUPPORT).isEmpty()) {
                if (!validated(tickets).isEmpty()) {
                    differences.add("assistenza VALIDATED non attesa");
                    wrong.addAll(validated(tickets));
                }
                return;
            }
            TestMessage.Expected expected = expected(OutcomeType.SUPPORT).getFirst();
            if (expected.stato() == OutcomeStatus.VALIDATED && validated(tickets).isEmpty()) {
                notValidated++;
            }
            if (expected.stato() == OutcomeStatus.FAILED) {
                wrong.addAll(validated(tickets));
                return; // Senza JSON non ci sono campi da confrontare
            }
            if (tickets.isEmpty() || tickets.getFirst().json() == null) {
                total += 3;
                differences.add("assistenza: non trovata");
                return;
            }
            Outcome ticket = tickets.getFirst();
            boolean sameReference = check("assistenza, riferimento ordine",
                    expected.riferimentoOrdine(), text(ticket.json(), "riferimentoOrdine"));
            boolean sameCode = check("assistenza, codice", expected.codiceArticolo(),
                    text(ticket.json(), "codiceArticolo"));
            checkDescription("assistenza, descrizione", expected.descrizione(),
                    text(ticket.json(), "descrizione"));
            if (ticket.status() == OutcomeStatus.VALIDATED && !(sameReference && sameCode)) {
                wrong.add(ticket);
            }
        }

        private boolean check(String field, Object expected, Object actual) {
            return count(field, expected, actual, Objects.equals(expected, actual));
        }

        /** Il testo può essere più lungo di quello atteso, ma deve essere copiato dal messaggio. */
        private void checkDescription(String field, String expected, String actual) {
            count(field, expected, actual, expected == null ? actual == null
                    : TextSearch.contains(actual, expected)
                            && TextSearch.contains(message.testo(), actual));
        }

        private boolean count(String field, Object expected, Object actual, boolean equal) {
            total++;
            if (equal) {
                correct++;
            } else {
                differences.add(field + ": atteso " + expected + ", ottenuto " + actual);
            }
            return equal;
        }

        private List<TestMessage.Expected> expected(OutcomeType type) {
            return message.esiti().stream().filter(outcome -> outcome.tipo() == type).toList();
        }

        private List<Outcome> actual(OutcomeType type) {
            return outcomes.stream().filter(outcome -> outcome.type() == type).toList();
        }
    }

    /**
     * Abbina ogni riga attesa alla riga letta che le somiglia di più. Una riga senza niente in
     * comune con quelle attese resta fuori.
     */
    private static Map<TestMessage.Line, ActualLine> pair(List<TestMessage.Line> expected,
            List<ActualLine> actual) {
        Map<TestMessage.Line, ActualLine> pairs = new IdentityHashMap<>();
        Set<Integer> used = new HashSet<>();
        for (int wanted = 7; wanted > 0; wanted--) {
            for (TestMessage.Line line : expected) {
                for (int i = 0; i < actual.size() && !pairs.containsKey(line); i++) {
                    if (!used.contains(i) && similarity(line, actual.get(i).json()) == wanted) {
                        pairs.put(line, actual.get(i));
                        used.add(i);
                    }
                }
            }
        }
        return pairs;
    }

    /** Il codice conta più della quantità, la quantità più della descrizione. */
    private static int similarity(TestMessage.Line expected, JsonNode actual) {
        return (same(expected.codiceArticolo(), text(actual, "codiceArticolo")) ? 4 : 0)
                + (same(expected.quantita(), quantity(actual)) ? 2 : 0)
                + (TextSearch.contains(text(actual, "descrizione"), expected.descrizione()) ? 1 : 0);
    }

    private static boolean same(Object expected, Object actual) {
        return expected != null && expected.equals(actual);
    }

    /** Le descrizioni non contano: sono testo libero per chi legge. */
    private static boolean sameData(TestMessage.Line expected, ActualLine actual) {
        return Objects.equals(expected.codiceArticolo(), text(actual.json(), "codiceArticolo"))
                && Objects.equals(expected.quantita(), quantity(actual.json()))
                && Objects.equals(expected.unitaMisura(), text(actual.json(), "unitaMisura"));
    }

    private static List<Outcome> validated(List<Outcome> outcomes) {
        return outcomes.stream()
                .filter(outcome -> outcome.status() == OutcomeStatus.VALIDATED).toList();
    }

    private static String text(JsonNode json, String field) {
        return json.path(field).textValue();
    }

    private static Integer quantity(JsonNode json) {
        JsonNode quantity = json.path("quantita");
        return quantity.isInt() ? quantity.intValue() : null;
    }
}
