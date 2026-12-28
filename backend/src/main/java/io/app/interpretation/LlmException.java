package io.app.interpretation;

/**
 * Errore tecnico del modello: timeout, connessione o risposta non leggibile. È l'unico errore per
 * cui l'interpretazione riprova.
 */
public class LlmException extends RuntimeException {

    public LlmException(String message) {
        super(message);
    }

    public LlmException(String message, Throwable cause) {
        super(message, cause);
    }
}
