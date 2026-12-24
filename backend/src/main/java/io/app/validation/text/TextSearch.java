package io.app.validation.text;

import java.util.Set;

/**
 * Ricerca di una frase nel testo, ignorando maiuscole, spazi ripetuti e segni tipografici.
 *
 * <p>La frase deve comparire come valore a sé: "123" non è presente in "AB-123" e "5 pezzi" non è
 * presente in "15 pezzi". Altrimenti un valore tagliato male sembrerebbe confermato dal testo.
 */
public final class TextSearch {

    /** Il punto dopo queste abbreviazioni non lega: in "n.4567" il numero è a sé. */
    static final Set<String> ABBREVIATIONS =
            Set.of("n", "nr", "num", "ord", "rif", "art", "cod", "pz", "qta", "qtà", "ca");

    private TextSearch() {
    }

    public static boolean contains(String text, String phrase) {
        if (text == null || phrase == null) {
            return false;
        }
        String target = normalize(phrase);
        return !target.isEmpty() && indexOf(normalize(text), target, 0) >= 0;
    }

    static String normalize(String text) {
        return NormalizedText.of(text).value();
    }

    /** Posizione della frase come valore a sé, o -1. I due testi devono essere già normalizzati. */
    static int indexOf(String text, String phrase, int from) {
        for (int at = text.indexOf(phrase, from); at >= 0; at = text.indexOf(phrase, at + 1)) {
            if (startsAlone(text, phrase, at) && endsAlone(text, phrase, at + phrase.length())) {
                return at;
            }
        }
        return -1;
    }

    private static boolean startsAlone(String text, String phrase, int start) {
        char first = phrase.charAt(0);
        if (start == 0 || !Character.isLetterOrDigit(first)) {
            return true;
        }
        char before = text.charAt(start - 1);
        if (start >= 2 && (before == 'x' || before == '×') && Character.isLetter(first)
                && Character.isDigit(text.charAt(start - 2))) {
            return true; // "10xAB-123"
        }
        if (Character.isLetterOrDigit(before)) {
            // "pz" è a sé in "10pz"
            return Character.isDigit(before) && phrase.chars().allMatch(Character::isLetter);
        }
        if (Character.isDigit(first) && before == '-') {
            return false; // "-5" non è 5
        }
        if (before == '.' && ABBREVIATIONS.contains(wordEndingAt(text, start - 1))) {
            return true;
        }
        return start < 2 || !joins(text.charAt(start - 2), before, first);
    }

    private static boolean endsAlone(String text, String phrase, int end) {
        char last = phrase.charAt(phrase.length() - 1);
        if (end == text.length() || !Character.isLetterOrDigit(last)) {
            return true;
        }
        char after = text.charAt(end);
        if (Character.isLetterOrDigit(after)) {
            return false;
        }
        if ((after == ',' || after == ':') && endsWithAcronym(phrase)) {
            return true; // "AB-123,10"
        }
        return end + 1 >= text.length() || !joins(last, after, text.charAt(end + 1));
    }

    private static boolean endsWithAcronym(String phrase) {
        return phrase.substring(phrase.lastIndexOf(' ') + 1).chars().anyMatch(Character::isLetter);
    }

    /** Vero se il separatore unisce i due caratteri in un solo valore, es. "AB-123" o "1.000". */
    private static boolean joins(char left, char separator, char right) {
        if (!Character.isLetterOrDigit(left) || !Character.isLetterOrDigit(right)) {
            return false;
        }
        if (separator == ',' || separator == ':') {
            return Character.isDigit(left) && Character.isDigit(right);
        }
        return "-_./".indexOf(separator) >= 0;
    }

    private static String wordEndingAt(String text, int end) {
        int start = end;
        while (start > 0 && Character.isLetterOrDigit(text.charAt(start - 1))) {
            start--;
        }
        return text.substring(start, end);
    }
}
