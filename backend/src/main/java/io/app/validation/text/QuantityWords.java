package io.app.validation.text;

import java.util.Collection;
import java.util.Set;
import java.util.stream.Collectors;

import io.app.validation.text.Token.Kind;

/**
 * Parole riconosciute attorno a una quantità. Quelle che la confermano stanno in configurazione, così
 * si possono aggiungere senza modificare il codice; quelle che la rendono dubbia stanno qui.
 */
final class QuantityWords {

    static final Set<String> CORRECTION = Set.of("anzi");
    /** Dopo una quantità, fanno pensare a un ripensamento. */
    static final Set<String> REGRETS =
            Set.of("no", "scusa", "scusate", "scusami", "scusatemi", "aspetta", "aspettate");
    static final Set<String> OR = Set.of("o", "oppure");
    static final Set<String> OF =
            Set.of("di", "del", "dello", "della", "dell", "dei", "degli", "delle");

    /** Rendono dubbia la quantità ovunque si trovino. */
    static final Set<String> UNCERTAIN = Set.of("decina", "decine", "dozzina", "dozzine",
            "quindicina", "ventina", "trentina", "quarantina", "cinquantina", "sessantina",
            "settantina", "ottantina", "novantina", "centinaio", "centinaia", "migliaio",
            "migliaia", "mila", "milione", "milioni", "paio", "qualche", "alcuni", "alcune",
            "parecchi", "parecchie", "circa", "incirca", "ca", "quasi", "almeno", "massimo", "max",
            "minimo", "min", "oltre", "forse", "magari", "eventualmente", "indicativamente",
            "approssimativamente", "orientativamente", "suppergiù", "pressappoco", "scarsi",
            "scarse", "abbondanti", "non");

    /** Non diventano note nemmeno se l'LLM le mette nella descrizione dell'articolo. */
    private static final Set<String> NEVER_KNOWN = Set.of("dai", "dagli", "dalle", "per", "con",
            "fino", "sino", "sui", "sugli", "sulle", "verso", "intorno", "attorno", "tipo", "ogni",
            "meno", "più", "piu", "tra", "fra", "sotto", "sopra", "entro", "come", "tot");

    private final Set<String> units;
    private final Set<String> before;
    private final Set<String> after;

    /**
     * @param units  unità di misura, es. "pz"
     * @param before parole che possono precedere una quantità, es. "servono" o "ordine di"
     * @param after  parole che possono seguirla, es. "viti"
     */
    QuantityWords(Collection<String> units, Collection<String> before, Collection<String> after) {
        this.units = normalize(units);
        this.before = normalize(before);
        this.after = normalize(after);
    }

    private static Set<String> normalize(Collection<String> words) {
        return words.stream().map(TextSearch::normalize).collect(Collectors.toUnmodifiableSet());
    }

    Set<String> units() {
        return units;
    }

    boolean isUnit(Token token) {
        return token != null && token.isWord(units);
    }

    /** @param previous parola ancora prima, può essere {@code null}: "di" vale in "ordine di" */
    boolean canPrecede(Token word, Token previous) {
        return word.isWord(before) || previous != null && previous.kind() == Kind.WORD
                && before.contains(previous.text() + " " + word.text());
    }

    boolean canFollow(Token word) {
        return word.isWord(after) || word.isWord(OF);
    }

    /** Vero se la parola può essere accettata perché l'LLM la riporta tra i dati della riga. */
    static boolean canBeLearned(String word) {
        return word.length() > 2 && !UNCERTAIN.contains(word) && !NEVER_KNOWN.contains(word);
    }
}
