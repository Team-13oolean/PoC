package io.app.ingestion;

/**
 * Errore di connessione, autenticazione o lettura della casella di posta elettronica.
 */
public class MailboxAccessException extends RuntimeException {

    public MailboxAccessException(String message, Throwable cause) {
        super(message, cause);
    }
}
