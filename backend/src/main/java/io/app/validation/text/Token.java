package io.app.validation.text;

import java.util.Set;

/**
 * Parte di un messaggio.
 *
 * @param text    testo normalizzato, oppure il codice articolo nel formato previsto
 * @param segment frase o riga di cui fa parte, vedi {@link OrderText}
 */
record Token(Kind kind, String text, int start, int end, int segment) {

    enum Kind {
        /** Codice articolo nel formato previsto. */
        CODE,
        /** Altra sigla con lettere e cifre: forse un codice in un formato diverso. */
        ACRONYM,
        /** Numero con un significato certo diverso dalla quantità: misura, data, percentuale. */
        EXPLAINED,
        RANGE, SLASH, NUMBER, WORD, SYMBOL
    }

    boolean isWord(Set<String> values) {
        return kind == Kind.WORD && values.contains(text);
    }

    boolean isSymbol(Set<String> values) {
        return kind == Kind.SYMBOL && values.contains(text);
    }

    boolean isNumeric() {
        return kind == Kind.NUMBER || kind == Kind.RANGE || kind == Kind.SLASH;
    }

    Token inSegment(int value) {
        return new Token(kind, text, start, end, value);
    }
}
