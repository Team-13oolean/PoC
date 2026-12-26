package io.app.ingestion;

import java.util.Optional;

/**
 * Accesso all'anagrafica clienti aziendale per associare il mittente di una richiesta
 * al corrispondente identificativo cliente ({@code customerId}).
 */
public interface CustomerDirectoryClient {

    /**
     * Cerca il codice cliente associato all'indirizzo e-mail indicato.
     *
     * @param email indirizzo e-mail del mittente
     * @return il codice cliente (es. {@code CLI-001}), oppure vuoto se non trovato, non attivo
     *         o temporaneamente non verificabile
     */
    Optional<String> findCustomerIdByEmail(String email);
}
