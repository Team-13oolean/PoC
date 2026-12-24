package io.app.validation.text;

import java.text.Normalizer;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;

/** Numeri interi scritti in lettere, fino a 999.999. */
public final class ItalianNumbers {

    private static final List<String> UP_TO_NINETEEN = List.of(
            "zero", "uno", "due", "tre", "quattro", "cinque", "sei", "sette", "otto", "nove",
            "dieci", "undici", "dodici", "tredici", "quattordici", "quindici", "sedici",
            "diciassette", "diciotto", "diciannove");
    private static final List<String> TENS = List.of(
            "", "", "venti", "trenta", "quaranta", "cinquanta", "sessanta", "settanta", "ottanta",
            "novanta");
    private static final String THOUSAND = "mille";
    private static final String THOUSANDS = "mila";

    /** Tutte le grafie dei numeri da 1 a 999: è più semplice elencarle che analizzarle. */
    private static final Map<String, Integer> UP_TO_999 = spellings();

    private ItalianNumbers() {
    }

    /**
     * Valore di un numero in lettere. Gli spazi non contano: "duecento cinquanta" vale 250.
     *
     * <p>"un" e "una" da soli non sono riconosciuti, perché di solito sono articoli.
     *
     * @return vuoto se il testo non è un solo numero, es. "uno due tre"
     */
    public static OptionalInt parse(String words) {
        String text = Normalizer.normalize(words, Normalizer.Form.NFD)
                .replaceAll("[\\p{M}\\s]", "")
                .toLowerCase(Locale.ROOT);
        if (text.equals("zero")) {
            return OptionalInt.of(0);
        }
        if (text.equals("un")) {
            return OptionalInt.empty();
        }
        if (text.startsWith(THOUSAND)) {
            return withRest(1000, text.substring(THOUSAND.length()));
        }
        int split = text.indexOf(THOUSANDS);
        if (split < 0) {
            return withRest(0, text);
        }
        Integer thousands = UP_TO_999.get(text.substring(0, split));
        return thousands == null || thousands == 1
                ? OptionalInt.empty()
                : withRest(thousands * 1000, text.substring(split + THOUSANDS.length()));
    }

    private static OptionalInt withRest(int base, String rest) {
        if (rest.isEmpty()) {
            return base == 0 ? OptionalInt.empty() : OptionalInt.of(base);
        }
        Integer value = UP_TO_999.get(rest);
        return value == null ? OptionalInt.empty() : OptionalInt.of(base + value);
    }

    private static Map<String, Integer> spellings() {
        Map<String, Integer> result = new HashMap<>();
        for (int n = 1; n < 100; n++) {
            for (String word : belowHundred(n)) {
                result.put(word, n);
            }
        }
        Map<String, Integer> belowHundred = Map.copyOf(result);
        for (int h = 1; h < 10; h++) {
            String hundred = (h == 1 ? "" : UP_TO_NINETEEN.get(h)) + "cento";
            int base = h * 100;
            result.put(hundred, base);
            belowHundred.forEach((word, n) -> {
                result.put(hundred + word, base + n);
                if (word.startsWith("o") || word.startsWith("u")) {
                    // "centotto", "duecentottanta"
                    result.put(hundred.substring(0, hundred.length() - 1) + word, base + n);
                }
            });
        }
        return Map.copyOf(result);
    }

    private static Set<String> belowHundred(int n) {
        Set<String> words = new LinkedHashSet<>();
        if (n < 20) {
            words.add(UP_TO_NINETEEN.get(n));
            if (n == 1) {
                words.add("un");
            }
            return words;
        }
        String ten = TENS.get(n / 10);
        int unit = n % 10;
        if (unit == 0) {
            words.add(ten);
            return words;
        }
        words.add(ten + UP_TO_NINETEEN.get(unit));
        String elided = ten.substring(0, ten.length() - 1);
        if (unit == 1) {
            words.add(elided + "uno");
            words.add(elided + "un");
        } else if (unit == 8) {
            words.add(elided + "otto");
        }
        return words;
    }
}
