package io.app.interpretation;

/** Nessun dato ricavabile dal messaggio: testo vuoto, oppure modello che non risponde. */
public class InterpretationFailedException extends RuntimeException {

    public InterpretationFailedException(String message) {
        super(message);
    }

    public InterpretationFailedException(String message, Throwable cause) {
        super(message, cause);
    }
}
