package io.app.interpretation;

import io.app.shared.ErrorCode;

/** Nessun dato ricavabile dal messaggio: testo vuoto, oppure modello che non risponde. */
public class InterpretationFailedException extends RuntimeException {

    private final ErrorCode code;

    public InterpretationFailedException(ErrorCode code, String message) {
        this(code, message, null);
    }

    public InterpretationFailedException(ErrorCode code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    /** @return {@code TESTO_VUOTO} oppure {@code ERRORE_TECNICO_LLM} */
    public ErrorCode code() {
        return code;
    }
}
