package io.app.core;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Fotografia di una richiesta registrata. Per modificarla si usa {@link RequestService}.
 *
 * @param customerId         ID del cliente, {@code null} se non riconosciuto: non va mai inviato
 *                           all'LLM
 * @param failureReason      motivo passato a {@code markFailed}, altrimenti {@code null}: i problemi
 *                           dei singoli esiti stanno in {@code outcomes}
 * @param extractedText      testo estratto e già anonimizzato, {@code null} prima di ESTRATTA
 * @param interpretationJson risultato dell'Interpretazione, {@code null} prima di INTERPRETATA
 * @param outcomes           esiti della Validazione, lista vuota finché non ci sono
 */
public record Request(
        UUID id,
        Channel channel,
        String externalMessageId,
        String sender,
        String customerId,
        Instant receivedAt,
        String content,
        List<Attachment> attachments,
        RequestStatus status,
        String failureReason,
        String extractedText,
        String interpretationJson,
        List<Outcome> outcomes) {
}
