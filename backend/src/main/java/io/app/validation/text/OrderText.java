package io.app.validation.text;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import io.app.validation.text.Token.Kind;

/**
 * Messaggio diviso in parole, numeri e codici articolo, e raggruppato in segmenti.
 *
 * <p>Un segmento finisce con un a capo o con la fine di un periodo. Non finisce accanto a parole che
 * legano, come in "2 scatole da / 12 di AB-123".
 */
public final class OrderText {

    /** Prende il posto di un codice già riconosciuto: non compare nei messaggi. */
    private static final char CODE_MARK = '\uE000';
    private static final String DECIMAL = "\\d+(?:[.,]\\d+)?";
    private static final int MAX_WORDS_IN_NUMBER = 6;

    private static final Set<String> LINKS_BEFORE = Set.of("da", "di", "x", "o", "oppure", "anzi");
    private static final Set<String> LINKS_AFTER =
            Set.of("da", "di", "x", "o", "oppure", "anzi", "no", "scusa", "scusate");
    private static final Set<String> END_OF_SENTENCE = Set.of("!", "?", ";");
    private static final Set<String> ONE = Set.of("un", "uno", "una");

    private final NormalizedText text;
    private final List<Token> tokens;
    /** Dove iniziano i codici riportati dall'LLM. */
    private final Set<Integer> readCodes;

    private OrderText(NormalizedText text, List<Token> tokens, Set<Integer> readCodes) {
        this.text = text;
        this.tokens = tokens;
        this.readCodes = readCodes;
    }

    /**
     * @param codeFragments codici così come l'LLM li ha letti nel testo; quelli fuori formato si
     *                      ignorano, perché potrebbero nascondere una quantità
     * @param knownUnits    unità di misura, già normalizzate
     */
    static OrderText of(String message, Collection<String> codeFragments,
            ItemCodeNormalizer itemCodes, Set<String> knownUnits) {
        NormalizedText text = NormalizedText.of(message);
        StringBuilder masked = new StringBuilder(text.value());
        Map<Integer, String> codes = new HashMap<>();
        // Prima i frammenti più lunghi: "ab cento" può far parte di "ab cento ventitré"
        codeFragments.stream().filter(Objects::nonNull).distinct()
                .sorted(Comparator.comparingInt(String::length).reversed())
                .forEach(fragment -> mask(masked, fragment, itemCodes, codes));

        List<Token> tokens = tokenize(masked.toString(), codes, itemCodes, pattern(knownUnits));
        return new OrderText(text,
                List.copyOf(joinNumberWords(withSegments(tokens, text), knownUnits)),
                Set.copyOf(codes.keySet()));
    }

    String value() {
        return text.value();
    }

    List<Token> tokens() {
        return tokens;
    }

    Token at(int index) {
        return index >= 0 && index < tokens.size() ? tokens.get(index) : null;
    }

    /** Falso se il codice è nel messaggio ma l'LLM non lo ha riportato. */
    boolean isReadByLlm(int code) {
        return readCodes.contains(tokens.get(code).start());
    }

    private static void mask(StringBuilder text, String fragment, ItemCodeNormalizer itemCodes,
            Map<Integer, String> codes) {
        Reading<String> code = itemCodes.read(fragment, fragment);
        if (!code.isValid()) {
            return;
        }
        String phrase = TextSearch.normalize(fragment);
        for (int at = TextSearch.indexOf(text.toString(), phrase, 0); at >= 0;
                at = TextSearch.indexOf(text.toString(), phrase, at + phrase.length())) {
            codes.put(at, code.value());
            for (int i = at; i < at + phrase.length(); i++) {
                text.setCharAt(i, CODE_MARK);
            }
        }
    }

    // I limiti alle ripetizioni evitano tempi lunghissimi con testi privi di senso
    private static Pattern pattern(Set<String> knownUnits) {
        // Parole che, attaccate a un numero, non formano una sigla: "pz.10", "n.10", "x10"
        String prefixes = knownUnits.stream().map(Pattern::quote)
                .collect(Collectors.joining("|", "(?:n|nr|qta|qtà|x|", ")"));
        return Pattern.compile(
                "(?<code>" + CODE_MARK + "+)"
                + "|(?<explained>\\[[^\\[\\]]{1,60}]"                                  // segnaposto
                + "|m" + DECIMAL + "(?:\\s?[x×]\\s?" + DECIMAL + "){0,4}"              // M8, M8x40
                + "|" + DECIMAL + "(?:\\s?[x×]\\s?" + DECIMAL + "){1,4}"               // 8x40
                + "|\\d{1,2}[/.-]\\d{1,2}[/.-](?:\\d{4}|\\d{2})(?!\\d)"               // 12/01/2027
                + "|\\d{4}-\\d{2}-\\d{2}(?!\\d)"                                       // 2027-01-12
                + "|\\d{1,2}:\\d{2}(?!\\d)"                                            // 14:30
                + "|" + DECIMAL + "\\s?%)"                                             // 20%
                + "|(?<acronym>(?!" + prefixes
                + "[-_./]?\\d)\\p{L}+[-_./]?\\d[\\p{L}\\d]*(?:[-_./][\\p{L}\\d]+){0,6})"
                + "|(?<range>\\d+-\\d+)"
                + "|(?<slash>\\d+/\\d+)"
                + "|(?<number>\\d+(?:[.,]\\d+){0,6})"
                + "|(?<word>\\p{L}+)"
                + "|(?<symbol>\\S)");
    }

    private static List<Token> tokenize(String masked, Map<Integer, String> codes,
            ItemCodeNormalizer itemCodes, Pattern pattern) {
        List<Token> result = new ArrayList<>();
        Matcher matcher = pattern.matcher(masked);
        while (matcher.find()) {
            Kind kind = matcher.group("code") != null ? Kind.CODE
                    : matcher.group("explained") != null ? Kind.EXPLAINED
                    : matcher.group("acronym") != null ? Kind.ACRONYM
                    : matcher.group("range") != null ? Kind.RANGE
                    : matcher.group("slash") != null ? Kind.SLASH
                    : matcher.group("number") != null ? Kind.NUMBER
                    : matcher.group("word") != null ? Kind.WORD
                    : Kind.SYMBOL;
            String value = matcher.group();
            if (kind == Kind.CODE) {
                value = codes.get(matcher.start());
            } else if (kind == Kind.ACRONYM) {
                // Un codice che l'LLM non ha riportato
                Reading<String> code = itemCodes.read(value, value);
                if (code.isValid()) {
                    kind = Kind.CODE;
                    value = code.value();
                }
            }
            result.add(new Token(kind, value, matcher.start(), matcher.end(), 0));
        }
        return result;
    }

    private static List<Token> withSegments(List<Token> tokens, NormalizedText text) {
        List<Token> result = new ArrayList<>();
        int segment = 0;
        for (int i = 0; i < tokens.size(); i++) {
            if (i > 0 && isBreak(tokens, i, text) && !isLinked(tokens, i)) {
                segment++;
            }
            result.add(tokens.get(i).inSegment(segment));
        }
        return result;
    }

    private static boolean isBreak(List<Token> tokens, int next, NormalizedText text) {
        Token before = tokens.get(next - 1);
        if (before.end() == tokens.get(next).start()) {
            return false;
        }
        return text.newLines().get(before.end())
                || before.isSymbol(END_OF_SENTENCE)
                || before.text().equals(".")
                        && !(next >= 2 && isAbbreviation(tokens.get(next - 2)));
    }

    /** Quasi tutte le parole italiane finiscono per vocale, le abbreviazioni no: "conf.", "max." */
    private static boolean isAbbreviation(Token token) {
        return token.kind() == Kind.WORD && (TextSearch.ABBREVIATIONS.contains(token.text())
                || "aeiouàèéìòóù".indexOf(token.text().charAt(token.text().length() - 1)) < 0);
    }

    private static boolean isLinked(List<Token> tokens, int next) {
        int before = next - 1;
        while (before > 0 && tokens.get(before).kind() == Kind.SYMBOL) {
            before--;
        }
        int after = next;
        while (after < tokens.size() - 1 && tokens.get(after).kind() == Kind.SYMBOL) {
            after++;
        }
        return tokens.get(before).isWord(LINKS_BEFORE) || tokens.get(after).isWord(LINKS_AFTER);
    }

    /** Trasforma in numeri le parole, es. "duecento cinquanta" in 250. */
    private static List<Token> joinNumberWords(List<Token> tokens, Set<String> knownUnits) {
        List<Token> result = new ArrayList<>();
        int from = 0;
        while (from < tokens.size()) {
            Token token = tokens.get(from);
            int next = from + 1;
            if (token.isWord(ONE)) {
                // Articolo o quantità? Conta solo davanti a un'unità o al codice
                Token following = next < tokens.size() ? tokens.get(next) : null;
                if (following != null
                        && (following.kind() == Kind.CODE || following.isWord(knownUnits))) {
                    token = number("1", token, token);
                }
            } else if (token.kind() == Kind.WORD) {
                int limit = Math.min(tokens.size(), from + MAX_WORDS_IN_NUMBER);
                for (int to = limit; to > from; to--) {
                    OptionalInt value = numberIn(tokens.subList(from, to));
                    if (value.isPresent()) {
                        token = number(String.valueOf(value.getAsInt()), token, tokens.get(to - 1));
                        next = to;
                        break;
                    }
                }
            }
            result.add(token);
            from = next;
        }
        return result;
    }

    private static Token number(String value, Token first, Token last) {
        return new Token(Kind.NUMBER, value, first.start(), last.end(), first.segment());
    }

    private static OptionalInt numberIn(List<Token> words) {
        int segment = words.get(0).segment();
        return words.stream()
                .allMatch(word -> word.kind() == Kind.WORD && word.segment() == segment)
                ? ItalianNumbers.parse(words.stream().map(Token::text).collect(Collectors.joining()))
                : OptionalInt.empty();
    }
}
