package io.app.validation.text;

import io.app.shared.ErrorCode;

/**
 * Valore ricavato dal testo, oppure il motivo per cui non è affidabile. Uno solo dei due è presente.
 */
public record Reading<T>(T value, ErrorCode error) {

    static <T> Reading<T> valid(T value) {
        return new Reading<>(value, null);
    }

    static <T> Reading<T> invalid(ErrorCode error) {
        return new Reading<>(null, error);
    }

    public boolean isValid() {
        return error == null;
    }

    /**
     * Confronta il valore del testo con quello dell'LLM.
     *
     * @param fromLlm  valore dell'LLM; se è {@code null} ma il testo ne contiene uno, i due discordano
     * @param mismatch errore da usare se i valori sono diversi
     */
    public Reading<T> confirm(T fromLlm, ErrorCode mismatch) {
        return !isValid() || value.equals(fromLlm) ? this : invalid(mismatch);
    }
}
