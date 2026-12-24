package io.app.validation.text;

import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import io.app.validation.ConfiguredService;
import io.app.validation.ValidationProperties;

/** Ricerca della quantità con le parole di {@code application.yml}. */
final class Quantities {

    private static final Pattern CODE = Pattern.compile("[A-Z]{2}-\\d{3}");

    private final ItemCodeNormalizer itemCodes;
    private final QuantityFinder finder;

    Quantities() {
        ValidationProperties rules = ConfiguredService.properties();
        this.itemCodes = new ItemCodeNormalizer(rules.itemCode().format(), rules.itemCode().output());
        this.finder = new QuantityFinder(itemCodes, rules.knownUnits(), rules.wordsBeforeQuantity(),
                rules.wordsAfterQuantity());
    }

    /** Quantità quando la frase d'origine è il testo intero. */
    Reading<Integer> find(String text, String codeText) {
        return find(text, text, codeText, List.of());
    }

    /** Vero se la quantità è affidabile. Il codice è il primo della frase. */
    boolean isClear(String text, String source, List<String> otherSources) {
        return find(text, source, codeIn(source), otherSources.stream()
                .map(Quantities::codeIn).toList()).isValid();
    }

    private Reading<Integer> find(String text, String source, String codeText,
            List<String> otherCodes) {
        String message = text == null ? "" : text;
        String code = codeText == null ? null : itemCodes.read(codeText, codeText).value();
        return finder.read(message, Stream.concat(Stream.ofNullable(codeText), otherCodes.stream())
                        .toList())
                .find(new QuantityFinder.Line(source, code, null, null)).reading();
    }

    private static String codeIn(String source) {
        return CODE.matcher(source).results().findFirst().orElseThrow().group();
    }
}
