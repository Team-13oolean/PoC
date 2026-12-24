package io.app.shared;

/**
 * Dati di una richiesta che servono alla validazione.
 *
 * @param customerId ID del cliente: non va mai inviato all'LLM
 * @param text       testo estratto e già anonimizzato
 */
public record RequestData(String requestId, String customerId, String text) {
}
