package io.app.validation.text;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import io.app.shared.ErrorCode;
import io.app.validation.text.Token.Kind;

/**
 * Cerca la quantità di una riga d'ordine nel messaggio intero, non solo nella frase indicata
 * dall'LLM, che può essere tagliata male.
 *
 * <p>Ogni numero vicino al codice è una quantità, ha un'altra spiegazione certa (misura, prezzo,
 * data...) oppure è dubbio. Una quantità è valida solo se è l'unica possibile e se si riconosce ciò
 * che le sta accanto: con una parola sconosciuta la riga è dubbia, non valida.
 */
public final class QuantityFinder {

    private static final Set<String> MONTHS = Set.of("gennaio", "febbraio", "marzo", "aprile",
            "maggio", "giugno", "luglio", "agosto", "settembre", "ottobre", "novembre", "dicembre");
    private static final Set<String> MEASURES = Set.of("mm", "cm", "dm", "m", "km", "mq", "mc", "g",
            "gr", "ml", "cl", "w", "kw", "v", "bar", "millimetri", "centimetri", "pollici",
            "giorno", "giorni", "gg", "ore", "settimana", "settimane", "mese", "mesi", "anni");
    private static final Set<String> CURRENCY = Set.of("€", "euro", "eur");
    private static final Set<String> HALF = Set.of("mezzo", "mezza");
    private static final Set<String> FRACTIONS = Set.of("1/2", "1/3", "2/3", "1/4", "3/4");
    private static final Set<String> ORDINAL = Set.of("°", "º", "ª");
    private static final Set<String> THANKS = Set.of("grazie");

    /** Il numero che segue identifica un documento, un cliente o una posizione. */
    private static final Set<String> DOCUMENTS = Set.of("ordine", "ord", "preventivo", "offerta",
            "fattura", "bolla", "ddt", "riferimento", "rif", "commessa", "ticket", "contratto",
            "lotto", "cliente", "riga", "pos", "posizione", "pag", "pagina");
    /** Il numero che segue è una caratteristica dell'articolo o un orario. */
    private static final Set<String> FEATURES = Set.of("din", "iso", "uni", "en", "ral", "aisi",
            "ip", "classe", "cl", "diametro", "ø", "lunghezza", "larghezza", "altezza", "spessore",
            "passo", "ore");
    private static final Set<String> DAYS = Set.of("il", "lunedì", "martedì", "mercoledì", "giovedì",
            "venerdì", "sabato", "domenica");
    private static final Set<String> NUMBER_LABELS = Set.of("n", "nr", "num", "numero");
    /** Si guarda ciò che viene prima: "lotto n. 88" non è una quantità, "servono altri 10" sì. */
    private static final Set<String> SKIPPED_WORDS = Set.of("n", "nr", "num", "numero", "i", "gli",
            "le", "altri", "altre", "ulteriori");
    private static final Set<String> SKIPPED_SYMBOLS = Set.of(".", ":", "°", "º", "'", "(", "\"");
    private static final Set<String> SYMBOLS_BEFORE =
            Set.of(",", ")", "!", "?", ";", "-", "+", "|", "*", "•", "·", "=");
    private static final Set<String> SYMBOLS_AFTER = Set.of(",", ".", ":", ";", ")", "(", "!",
            "|", "*", "•", "\"", "'", "=", "€");
    /** Ammessi solo se staccati: "10 - vite" sì, "10-" e "10+" no. */
    private static final Set<String> SPACED_SYMBOLS_AFTER = Set.of("-", "+");
    /** Tra un codice e un numero, introducono un altro articolo: "AB-123 e 5 rondelle". */
    private static final Set<String> ADDITIONS =
            Set.of("e", "ed", "poi", "più", "piu", "inoltre", "anche");
    private static final Set<String> PER = Set.of("per", "a", "ad", "al", "alla", "ogni", "la");
    private static final Set<String> TIMES = Set.of("x");

    private final ItemCodeNormalizer itemCodes;
    private final QuantityWords words;
    private final Set<String> measures;

    public QuantityFinder(ItemCodeNormalizer itemCodes, Collection<String> knownUnits,
            Collection<String> wordsBefore, Collection<String> wordsAfter) {
        this.itemCodes = itemCodes;
        this.words = new QuantityWords(knownUnits, wordsBefore, wordsAfter);
        this.measures = new HashSet<>(MEASURES);
        this.measures.removeAll(words.units());
    }

    /** Prepara un messaggio, una volta sola per tutte le sue righe. */
    public Message read(String text, Collection<String> itemCodeTexts) {
        return new Message(OrderText.of(text, itemCodeTexts, itemCodes, words.units()));
    }

    /**
     * Ciò che l'LLM ha letto di una riga.
     *
     * @param sourceText  frase d'origine; {@code null} se va considerato il messaggio intero
     * @param itemCode    codice nel formato previsto, {@code null} se non è valido
     * @param description descrizione dell'articolo: se è nel testo, le sue parole sono note
     */
    public record Line(String sourceText, String itemCode, String unitOfMeasure,
            String description) {
    }

    /**
     * @param reading    quantità, o il motivo per cui non è affidabile
     * @param doubt      parola o simbolo che la rende dubbia, può essere {@code null}
     * @param unitNearby vero se l'unità letta dall'LLM è accanto alla quantità
     * @param codes      posizioni del codice nel messaggio: due righe non possono usare la stessa
     */
    public record Result(Reading<Integer> reading, String doubt, boolean unitNearby,
            Set<Integer> codes) {

        private static Result invalid(ErrorCode error, String doubt) {
            return new Result(Reading.invalid(error), doubt, false, Set.of());
        }
    }

    /** Messaggio pronto per la ricerca delle quantità. */
    public final class Message {

        private final OrderText text;
        private final QuantityOwners owners;
        private final long codes;

        private Message(OrderText text) {
            this.text = text;
            this.owners = new QuantityOwners(text, words, this::isRelevant);
            this.codes = text.tokens().stream().filter(token -> token.kind() == Kind.CODE).count();
        }

        public Result find(Line line) {
            List<Result> results = new ArrayList<>();
            if (line.sourceText() == null) {
                results.addAll(findIn(line, 0, text.value().length()));
            } else {
                String source = TextSearch.normalize(line.sourceText());
                int at = source.isEmpty() ? -1 : TextSearch.indexOf(text.value(), source, 0);
                while (at >= 0) {
                    int end = at + source.length();
                    results.addAll(findIn(line, at, end));
                    at = TextSearch.indexOf(text.value(), source, end);
                }
            }
            if (results.isEmpty()) {
                return Result.invalid(ErrorCode.QUANTITA_ASSENTE, null);
            }
            // La stessa frase può comparire più volte: vale solo se dà sempre lo stesso risultato
            Result first = results.get(0);
            if (results.stream().anyMatch(result -> !result.reading().equals(first.reading()))) {
                return Result.invalid(ErrorCode.QUANTITA_AMBIGUA, null);
            }
            return new Result(first.reading(), first.doubt(),
                    results.stream().allMatch(Result::unitNearby),
                    results.stream().flatMap(result -> result.codes().stream())
                            .collect(Collectors.toUnmodifiableSet()));
        }

        /** Un risultato per ogni presenza del codice nella frase. */
        private List<Result> findIn(Line line, int start, int end) {
            List<Integer> inside = IntStream.range(0, text.tokens().size())
                    .filter(i -> text.at(i).start() >= start && text.at(i).end() <= end)
                    .boxed().toList();
            Set<String> learned = learnedWords(line);
            List<Integer> own = inside.stream()
                    .filter(i -> text.at(i).kind() == Kind.CODE
                            && text.at(i).text().equals(line.itemCode()))
                    .toList();
            if (own.isEmpty()) {
                // La riga non sarà valida: la quantità serve a chi la completa
                return List.of(evaluate(inside.stream().filter(this::isRelevant).toList(), -1,
                        inside, line, learned));
            }
            return own.stream().map(code -> findFor(code, inside, line, learned)).toList();
        }

        private Result findFor(int code, List<Integer> inside, Line line, Set<String> learned) {
            // Un numero su un'altra riga del testo, es. in una tabella con una cella per riga
            boolean elsewhere = inside.stream().anyMatch(i -> isRelevant(i)
                    && text.at(i).segment() != text.at(code).segment());
            if (elsewhere && codes > 1) {
                return Result.invalid(ErrorCode.QUANTITA_AMBIGUA, null);
            }
            List<Integer> candidates = elsewhere
                    ? IntStream.range(0, text.tokens().size()).filter(this::isRelevant).boxed().toList()
                    : owners.of(code);
            Result result = evaluate(candidates, code, inside, line, learned);
            boolean otherCode = inside.stream()
                    .anyMatch(i -> i != code && text.at(i).kind() == Kind.CODE);
            return result.reading().isValid() && (otherCode || isNearForgottenLine(code))
                    ? Result.invalid(ErrorCode.QUANTITA_AMBIGUA, null)
                    : result;
        }

        /** Vero se nella stessa frase c'è un articolo con la sua quantità che l'LLM non ha riportato. */
        private boolean isNearForgottenLine(int code) {
            return IntStream.range(0, text.tokens().size())
                    .filter(i -> text.at(i).kind() == Kind.CODE && !text.isReadByLlm(i)
                            && text.at(i).segment() == text.at(code).segment())
                    .anyMatch(i -> owners.of(i).stream().anyMatch(q -> text.at(q).isNumeric()));
        }

        /**
         * @param positions numeri e parole che riguardano la quantità del codice
         * @param code      posizione del codice, o -1
         * @param inside    posizioni che fanno parte della frase d'origine
         */
        private Result evaluate(List<Integer> positions, int code, List<Integer> inside, Line line,
                Set<String> learned) {
            int correction = -1;
            for (int i = 0; i < positions.size(); i++) {
                if (text.at(positions.get(i)).isWord(QuantityWords.CORRECTION)) {
                    correction = i;
                }
            }
            List<Integer> numbers = new ArrayList<>();
            String uncertain = null;
            String notPositiveInteger = null;
            String regret = null;

            for (int i : positions.subList(correction + 1, positions.size())) {
                Token token = text.at(i);
                Token before = neighbour(i, -1);
                if (token.kind() == Kind.NUMBER) {
                    if (is(before, QuantityWords.OR) && !numbers.isEmpty()) {
                        uncertain = before.text(); // "tre o quattro"
                    } else if (positiveInteger(token.text()) == null || isNegative(i)) {
                        notPositiveInteger = token.text();
                    } else {
                        numbers.add(i);
                    }
                } else if (token.isWord(HALF) || FRACTIONS.contains(token.text())) {
                    notPositiveInteger = token.text();
                } else if (token.isWord(QuantityWords.OR)) {
                    regret = token.text();
                } else if (token.isWord(QuantityWords.REGRETS)) {
                    regret = numbers.isEmpty() ? regret : token.text();
                } else {
                    uncertain = token.text(); // "circa", "10-15"
                }
            }

            if (uncertain != null) {
                return Result.invalid(ErrorCode.QUANTITA_INCERTA, uncertain);
            }
            if (notPositiveInteger != null) {
                return Result.invalid(ErrorCode.QUANTITA_NON_INTERA_POSITIVA, notPositiveInteger);
            }
            if (numbers.isEmpty()) {
                // "10 pezzi, anzi no": c'è una correzione, ma non si sa quale sia la quantità
                return Result.invalid(correction >= 0
                        ? ErrorCode.QUANTITA_INCERTA : ErrorCode.QUANTITA_ASSENTE, null);
            }
            int number = numbers.get(0);
            if (numbers.size() > 1 || owners.isContested(number) || !inside.contains(number)) {
                return Result.invalid(ErrorCode.QUANTITA_AMBIGUA, null);
            }
            String doubt = Stream.of(regret, doubtBefore(number, learned),
                            doubtAfter(number, code, learned), correction < 0 ? addition(code, number) : null)
                    .filter(Objects::nonNull).findFirst().orElse(null);
            return doubt != null
                    ? Result.invalid(ErrorCode.QUANTITA_INCERTA, doubt)
                    : new Result(Reading.valid(positiveInteger(text.at(number).text())), null,
                            isUnitNearby(number, line.unitOfMeasure()),
                            code < 0 ? Set.of() : Set.of(code));
        }

        /** Vero se la posizione può riguardare una quantità. */
        private boolean isRelevant(int i) {
            Token token = text.at(i);
            return switch (token.kind()) {
                case NUMBER, RANGE -> !isExplained(i);
                case SLASH -> !isExplained(i) && (FRACTIONS.contains(token.text())
                        || words.isUnit(neighbour(i, 1)) || !isDayAndMonth(token.text()));
                case WORD -> token.isWord(QuantityWords.UNCERTAIN) || token.isWord(HALF)
                        || token.isWord(QuantityWords.OR) || token.isWord(QuantityWords.REGRETS)
                        || token.isWord(QuantityWords.CORRECTION);
                default -> false;
            };
        }

        /** Parola vicina dello stesso segmento, o {@code null}. */
        private Token neighbour(int i, int offset) {
            Token token = text.at(i + offset);
            return token != null && token.segment() == text.at(i).segment() ? token : null;
        }

        // --- Numeri con un'altra spiegazione

        private boolean isExplained(int i) {
            Token next = neighbour(i, 1);
            if (words.isUnit(next)) {
                return false;
            }
            return is(next, measures)
                    || is(next, MONTHS)
                    || next != null && next.isSymbol(ORDINAL)
                    || isListMarker(i)
                    || isYear(i)
                    || isPrice(i)
                    || isGluedToLetters(i)
                    || isThanks(i)
                    || isLabelled(i);
        }

        /** "1) 5 AB-123". */
        private boolean isListMarker(int i) {
            Token next = neighbour(i, 1);
            return neighbour(i, -1) == null && text.at(i).text().length() <= 2
                    && next != null && next.text().equals(")");
        }

        private boolean isYear(int i) {
            return text.at(i).text().matches("\\d{4}") && is(neighbour(i, -1), MONTHS);
        }

        private boolean isPrice(int i) {
            if (text.at(i).text()
                    .matches("(?:\\d+|\\d{1,3}(?:\\.\\d{3})+),\\d{2}|\\d+\\.\\d{2}")) {
                return true;
            }
            // In "10 € 2,50" il simbolo riguarda il numero con i decimali; in "10 € 5" non si sa
            return isCurrency(neighbour(i, 1)) && !isNumber(neighbour(i, 2))
                    || isCurrency(neighbour(i, -1)) && !isNumber(neighbour(i, -2));
        }

        /** "3d" è una sigla, "10x" no. */
        private boolean isGluedToLetters(int i) {
            Token next = neighbour(i, 1);
            return next != null && next.start() == text.at(i).end() && !next.isWord(TIMES)
                    && (next.kind() == Kind.WORD || next.kind() == Kind.EXPLAINED
                    || next.kind() == Kind.ACRONYM);
        }

        /** "grazie mille", "mille grazie". */
        private boolean isThanks(int i) {
            return text.at(i).text().equals("1000")
                    && (is(neighbour(i, -1), THANKS) || is(neighbour(i, 1), THANKS));
        }

        /** "fattura n. 88", "DIN 933", "il 12"; non "ordine 10 AB-123", dove non si sa. */
        private boolean isLabelled(int i) {
            int offset = -1;
            while (is(neighbour(i, offset), NUMBER_LABELS)
                    || neighbour(i, offset) != null && neighbour(i, offset).isSymbol(SKIPPED_SYMBOLS)) {
                offset--;
            }
            Token label = neighbour(i, offset);
            Token next = neighbour(i, 1);
            boolean beforeCode = next != null
                    && (next.kind() == Kind.CODE || next.kind() == Kind.ACRONYM || next.isWord(TIMES));
            return !beforeCode && (is(label, DOCUMENTS)
                    || is(label, FEATURES) || is(label, DAYS));
        }

        // --- Cosa c'è accanto alla quantità

        /** @return la parola o il simbolo che rende dubbio il numero, o {@code null} */
        private String doubtBefore(int number, Set<String> learned) {
            boolean hasUnit = words.isUnit(neighbour(number, 1));
            int offset = -1;
            while (true) {
                Token token = neighbour(number, offset);
                if (token == null) {
                    return null;
                }
                if (token.kind() == Kind.SYMBOL) {
                    if (token.isSymbol(SYMBOLS_BEFORE)) {
                        return null;
                    }
                    if (!token.isSymbol(SKIPPED_SYMBOLS)) {
                        return token.text(); // "~10"
                    }
                } else if (token.kind() != Kind.WORD) {
                    return null; // un codice o un numero già spiegato
                } else if (isEndOfExplained(number + offset)) {
                    return null; // "12 mm 10 pz"
                } else if (token.isWord(TIMES)) {
                    // "AB-123 x 10" sì, "2 scatole x 12" no
                    Token multiplied = neighbour(number, offset - 1);
                    return multiplied != null && multiplied.kind() == Kind.CODE ? null : token.text();
                } else if (!token.isWord(SKIPPED_WORDS)) {
                    boolean known = words.isUnit(token)
                            ? !hasUnit && words.canPrecede(token, null) // "confezione 100 pz"
                            : words.canPrecede(token, neighbour(number, offset - 1))
                                    || hasUnit && (learned.contains(token.text())
                                    || token.text().equals("ordine"));
                    return known ? null : token.text();
                }
                offset--;
            }
        }

        /** Vero per "mm" in "12 mm", "gennaio" in "12 gennaio", "euro" in "2 euro". */
        private boolean isEndOfExplained(int i) {
            Token token = text.at(i);
            Token before = neighbour(i, -1);
            return (token.isWord(measures) || token.isWord(MONTHS) || token.isWord(CURRENCY))
                    && before != null && (before.kind() == Kind.EXPLAINED
                    || before.kind() == Kind.NUMBER && isExplained(i - 1));
        }

        private String doubtAfter(int number, int code, Set<String> learned) {
            int offset = 1;
            Token next = neighbour(number, offset);
            boolean hasUnit = words.isUnit(next)
                    || next != null && next.kind() == Kind.WORD && learned.contains(next.text());
            if (hasUnit) {
                next = neighbour(number, ++offset);
            }
            boolean beforeCode = next != null && next.kind() == Kind.CODE;
            if (beforeCode) {
                next = neighbour(number, ++offset);
            }
            Token following = neighbour(number, offset + 1);
            if (is(next, PER) && (words.isUnit(following) || isAbbreviatedUnit(following))) {
                return next.text() + " " + following.text(); // "10 pz per confezione"
            }
            if (next == null || beforeCode) {
                return null;
            }
            if (code < 0) {
                return next.kind() != Kind.WORD || hasUnit || words.canFollow(next)
                        ? null : next.text(); // la riga non ha un codice valido: basta la quantità
            }
            if (next.kind() == Kind.ACRONYM) {
                return next.text(); // "5 CD-4567": forse un codice in un altro formato
            }
            if (next.isWord(QuantityWords.OF)) {
                return following != null && following.kind() == Kind.ACRONYM
                        ? following.text() : null;
            }
            if (next.kind() == Kind.SYMBOL) {
                boolean spaced = next.isSymbol(SPACED_SYMBOLS_AFTER)
                        && next.start() > text.at(number + offset - 1).end();
                return spaced || next.isSymbol(SYMBOLS_AFTER) ? null : next.text(); // "10 pz/conf"
            }
            if (next.isWord(TIMES)) {
                return following != null && following.kind() == Kind.CODE ? null : next.text();
            }
            return next.kind() != Kind.WORD || hasUnit || words.canFollow(next)
                    ? null : next.text();
        }

        private boolean isAbbreviatedUnit(Token token) {
            return token != null && token.kind() == Kind.WORD && token.text().length() >= 2
                    && words.units().stream().anyMatch(unit -> unit.length() > token.text().length()
                    && unit.startsWith(token.text()));
        }

        /** "AB-123 e 5 rondelle": la quantità è di un altro articolo, anche se non ha un codice. */
        private String addition(int code, int number) {
            if (code < 0 || text.at(code).segment() != text.at(number).segment()) {
                return null;
            }
            return IntStream.range(Math.min(code, number) + 1, Math.max(code, number))
                    .mapToObj(text::at)
                    .filter(token -> token.isWord(ADDITIONS) || token.text().equals("+"))
                    .map(Token::text).findFirst().orElse(null);
        }

        private boolean isUnitNearby(int number, String unit) {
            if (unit == null || TextSearch.normalize(unit).isEmpty()) {
                return false;
            }
            String target = TextSearch.normalize(unit);
            String before = text.value().substring(0, text.at(number).start())
                    .replaceFirst("[ .:]+$", "");
            String after = text.value().substring(text.at(number).end()).stripLeading();
            return after.startsWith(target) && TextSearch.indexOf(after, target, 0) == 0
                    || before.endsWith(target)
                    && TextSearch.indexOf(before, target, before.length() - target.length()) >= 0;
        }

        private boolean isNegative(int i) {
            Token before = neighbour(i, -1);
            return before != null && (before.text().equals("meno")
                    || before.text().equals("-") && before.end() == text.at(i).start()
                    // "AB-123 -5" è negativo, "AB-123-5" non si divide così
                    && (neighbour(i, -2) == null || neighbour(i, -2).end() < before.start()));
        }

        /** Parole dell'LLM presenti nel messaggio: descrivono l'articolo o sono la sua unità. */
        private Set<String> learnedWords(Line line) {
            return Stream.of(line.description(), line.unitOfMeasure())
                    .filter(phrase -> TextSearch.contains(text.value(), phrase))
                    .flatMap(phrase -> Stream.of(TextSearch.normalize(phrase).split("[^\\p{L}]+")))
                    .filter(QuantityWords::canBeLearned)
                    .collect(Collectors.toUnmodifiableSet());
        }
    }

    // --- Funzioni sulle singole parti

    private static boolean is(Token token, Set<String> values) {
        return token != null && token.isWord(values);
    }

    private static boolean isNumber(Token token) {
        return token != null && token.kind() == Kind.NUMBER;
    }

    private static boolean isCurrency(Token token) {
        return token != null && CURRENCY.contains(token.text());
    }

    private static boolean isDayAndMonth(String text) {
        String[] parts = text.split("/");
        if (parts[0].length() > 2 || parts[1].length() > 2) {
            return false;
        }
        int day = Integer.parseInt(parts[0]);
        int month = Integer.parseInt(parts[1]);
        return day >= 1 && day <= 31 && month >= 1 && month <= 12;
    }

    /**
     * Il punto separa le migliaia. I decimali sono ammessi solo se sono zeri, es. "10,00"; "10,000"
     * no, perché potrebbe voler dire diecimila.
     *
     * @return {@code null} se il testo non è un intero positivo
     */
    private static Integer positiveInteger(String text) {
        String integer = text.replaceFirst("[.,]0{1,2}$", "");
        if (!integer.matches("\\d+|\\d{1,3}(?:\\.\\d{3})+")) {
            return null;
        }
        String digits = integer.replace(".", "");
        if (digits.length() > 9) {
            return null;
        }
        int value = Integer.parseInt(digits);
        return value > 0 ? value : null;
    }
}
