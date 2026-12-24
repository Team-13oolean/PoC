package io.app.validation.text;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Riconosce un numero d'ordine dalle parole che lo introducono, es. "ordine n. 4567". */
public final class OrderReference {

    /** Una parola sola con almeno una cifra: "4567", "ORD-2027-15". */
    private static final Pattern FORMAT = Pattern.compile("(?=\\D*\\d)[\\p{L}\\d]+(?:[-_./][\\p{L}\\d]+)*");
    private static final Pattern DATE =
            Pattern.compile("\\d{1,2}[/.-]\\d{1,2}(?:[/.-]\\d{2,4})?|\\d{4}-\\d{2}-\\d{2}");
    /** Parole ammesse tra "ordine" e il numero. */
    private static final String FILLERS =
            "(?:[ .:°º#]*(?:d'acquisto|di acquisto|numero|num|nr|n|id)\\b)*[ .:°º#]*";
    private static final Pattern NEXT_WORD = Pattern.compile(" ([^ ,.;:]+)(?: ([^ ,.;:]+))?");

    private final Pattern introduction;
    private final Pattern unit;
    private final ItemCodeNormalizer itemCodes;

    /**
     * @param orderWords parole che introducono il numero, es. "ordine"
     * @param knownUnits unità di misura: in "ordine 5 pezzi" il 5 è una quantità
     */
    public OrderReference(List<String> orderWords, List<String> knownUnits,
            ItemCodeNormalizer itemCodes) {
        this.introduction = Pattern.compile(
                "(?<![\\p{L}\\d])(?:" + alternatives(orderWords) + ")(?![\\p{L}\\d])" + FILLERS + "$");
        this.unit = Pattern.compile(alternatives(knownUnits));
        this.itemCodes = itemCodes;
    }

    private static String alternatives(List<String> words) {
        return words.stream().map(TextSearch::normalize).map(Pattern::quote)
                .collect(Collectors.joining("|"));
    }

    public boolean isValid(String reference, String message) {
        if (reference == null) {
            return false;
        }
        String number = TextSearch.normalize(reference);
        if (!FORMAT.matcher(number).matches() || DATE.matcher(number).matches()
                || itemCodes.read(number, number).isValid()) {
            return false;
        }
        String text = TextSearch.normalize(message);
        for (int at = TextSearch.indexOf(text, number, 0); at >= 0;
                at = TextSearch.indexOf(text, number, at + number.length())) {
            if (introduction.matcher(text.substring(0, at)).find()
                    && !isQuantity(text, at + number.length())) {
                return true;
            }
        }
        return false;
    }

    /** "ordine 5 pezzi", "ordine 5 AB-123". */
    private boolean isQuantity(String text, int end) {
        Matcher next = NEXT_WORD.matcher(text).region(end, text.length());
        if (!next.lookingAt()) {
            return false;
        }
        String first = next.group(1);
        String both = next.group(2) == null ? first : first + " " + next.group(2);
        return unit.matcher(first).matches()
                || itemCodes.read(first, first).isValid()
                || itemCodes.read(both, both).isValid();
    }
}
