package io.app.validation.text;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.OptionalInt;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.app.shared.ErrorCode;

/** Converte nel formato previsto un codice articolo scritto a mano o dettato. */
public final class ItemCodeNormalizer {

    private static final Pattern SEPARATORS = Pattern.compile("[\\s_./-]+");
    /** Una sigla seguita da altro, es. "AB-12 3": il codice può finire prima. */
    private static final Pattern ENDS_EARLY =
            Pattern.compile(".*\\p{L}[-_./]?\\d\\S*\\s+\\S.*");
    private static final Pattern OUTER_PUNCTUATION =
            Pattern.compile("^[\\s,;:.!?()\"']+|[\\s,;:.!?()\"']+$");
    private static final Pattern NEXT_WORD = Pattern.compile("[ -]([\\p{L}\\d]+)");
    /** Un codice dettato ha poche parole: oltre questo limite non è un codice. */
    private static final int MAX_PARTS = 12;

    private final Pattern format;
    private final String output;

    /**
     * @param format applicato dopo aver tolto spazi e separatori
     * @param output forma finale, con i gruppi di {@code format}
     */
    public ItemCodeNormalizer(Pattern format, String output) {
        this.format = format;
        this.output = output;
    }

    /** Come {@link #read(String, String, String)}, se la frase è l'intero messaggio. */
    public Reading<String> read(String fragment, String text) {
        return read(fragment, text, text);
    }

    /**
     * Legge il codice dal frammento indicato dall'LLM.
     *
     * @param fragment codice così come appare nel testo
     * @param source   frase in cui il frammento deve comparire
     * @param message  messaggio intero: dice se il codice può continuare oltre il frammento
     */
    public Reading<String> read(String fragment, String source, String message) {
        if (!TextSearch.contains(source, fragment)) {
            return Reading.invalid(ErrorCode.CODICE_ASSENTE);
        }
        String code = OUTER_PUNCTUATION.matcher(TextSearch.normalize(fragment)).replaceAll("");
        List<String> parts = parts(code);
        if (parts.isEmpty() || parts.size() > MAX_PARTS) {
            return Reading.invalid(ErrorCode.CODICE_FUORI_FORMATO);
        }

        Set<String> codes = new LinkedHashSet<>();
        collect(parts, 0, "", codes);
        if (codes.isEmpty()) {
            return Reading.invalid(ErrorCode.CODICE_FUORI_FORMATO);
        }
        // "ab venti tre" si legge AB23, fuori formato: AB-203 sarebbe solo un'ipotesi
        String natural = format(naturalReading(parts));
        return codes.size() == 1 && natural != null
                && !ENDS_EARLY.matcher(code).matches() && !canContinue(code, parts, message)
                ? Reading.valid(natural)
                : Reading.invalid(ErrorCode.CODICE_AMBIGUO);
    }

    private static List<String> parts(String code) {
        return Arrays.stream(SEPARATORS.split(code)).filter(part -> !part.isEmpty()).toList();
    }

    /**
     * Vero se anche con la parola che segue si ottiene un codice: in "ab cento ventitré pezzi" non si
     * sa se il codice è AB-100 o AB-123.
     */
    private boolean canContinue(String code, List<String> parts, String message) {
        String text = TextSearch.normalize(message);
        for (int at = TextSearch.indexOf(text, code, 0); at >= 0;
                at = TextSearch.indexOf(text, code, at + code.length())) {
            Matcher next = NEXT_WORD.matcher(text).region(at + code.length(), text.length());
            if (next.lookingAt()) {
                List<String> longer = new ArrayList<>(parts);
                longer.add(next.group(1));
                Set<String> codes = new LinkedHashSet<>();
                collect(longer, 0, "", codes);
                if (!codes.isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Prova ogni modo di raggruppare le parole in numeri e tiene i codici nel formato previsto. */
    private void collect(List<String> parts, int from, String prefix, Set<String> codes) {
        if (from == parts.size()) {
            String code = format(prefix);
            if (code != null) {
                codes.add(code);
            }
            return;
        }
        collect(parts, from + 1, prefix + parts.get(from), codes);
        for (int to = from + 1; to <= parts.size(); to++) {
            OptionalInt number = ItalianNumbers.parse(String.join("", parts.subList(from, to)));
            if (number.isPresent()) {
                collect(parts, to, prefix + number.getAsInt(), codes);
            }
        }
    }

    /** Lettura più naturale: unisce più parole possibili in ogni numero. */
    private static String naturalReading(List<String> parts) {
        StringBuilder result = new StringBuilder();
        int from = 0;
        while (from < parts.size()) {
            int next = from + 1;
            String value = parts.get(from);
            for (int to = parts.size(); to > from; to--) {
                OptionalInt number = ItalianNumbers.parse(String.join("", parts.subList(from, to)));
                if (number.isPresent()) {
                    value = String.valueOf(number.getAsInt());
                    next = to;
                    break;
                }
            }
            result.append(value);
            from = next;
        }
        return result.toString();
    }

    private String format(String compact) {
        Matcher matcher = format.matcher(compact.toUpperCase(Locale.ROOT));
        return matcher.matches() ? matcher.replaceFirst(output) : null;
    }
}
