package io.app.validation.text;

import java.text.Normalizer;
import java.util.BitSet;
import java.util.Locale;

/**
 * Testo in minuscolo, con spazi singoli e segni tipografici semplici, che ricorda dove erano gli a
 * capo. Ogni confronto con il testo passa da qui, così due parti del codice non lo leggono in modo
 * diverso.
 */
record NormalizedText(String value, BitSet newLines) {

    static NormalizedText of(String original) {
        String source = Normalizer.normalize(original, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        StringBuilder text = new StringBuilder(source.length());
        BitSet newLines = new BitSet();
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            if (Character.isWhitespace(c) || Character.isSpaceChar(c)) {
                if (text.length() > 0 && text.charAt(text.length() - 1) != ' ') {
                    text.append(' ');
                }
                if (text.length() > 0 && isNewLine(c)) {
                    newLines.set(text.length() - 1);
                }
            } else if (Character.getType(c) != Character.FORMAT) { // spazi di larghezza zero
                text.append(simple(c));
            }
        }
        return new NormalizedText(text.toString().stripTrailing(), newLines);
    }

    private static boolean isNewLine(char c) {
        return c == '\n' || c == '\r' || c == '\u2028' || c == '\u2029';
    }

    private static char simple(char c) {
        if (Character.getType(c) == Character.DASH_PUNCTUATION || c == '\u2212') {
            return '-';
        }
        return switch (c) {
            case '\u2018', '\u2019', '\u201B', '\u02BC', '\u00B4', '`' -> '\'';
            case '\u201C', '\u201D', '\u201E', '\u00AB', '\u00BB' -> '"';
            default -> c;
        };
    }
}
