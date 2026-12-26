package io.app.ingestion;

import java.util.function.Consumer;

/**
 * Astrazione per la lettura dei messaggi da una casella di posta elettronica.
 */
public interface EmailMailboxClient {

    /**
     * Si connette alla casella configurata, legge i messaggi disponibili e li consegna
     * uno alla volta al {@code consumer}.
     *
     * @param consumer azione da eseguire per ogni messaggio letto
     * @throws MailboxAccessException se la connessione, l'autenticazione o l'apertura della casella falliscono
     */
    void poll(Consumer<IncomingEmail> consumer);
}
