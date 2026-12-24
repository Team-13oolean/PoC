package io.app.validation;

import java.util.regex.Pattern;

/** Segnaposto messi dall'anonimizzazione, es. {@code [INDIRIZZO_1]}. */
final class Placeholders {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\[[^\\[\\]]+]");

    private Placeholders() {
    }

    /**
     * Vero se ogni segnaposto del valore compare nel testo ricevuto, maiuscole comprese: un altro
     * modulo deve poterlo riconoscere per rimettere il valore originale.
     */
    static boolean allExist(String value, String text) {
        return PLACEHOLDER.matcher(value).results()
                .allMatch(match -> text.contains(match.group()));
    }
}
