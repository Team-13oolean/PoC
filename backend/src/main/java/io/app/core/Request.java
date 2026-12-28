package io.app.core;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Fotografia di una richiesta registrata. Per modificarla si usa {@link RequestService}.
 *
 * @param customerId         ID del cliente, {@code null} se non riconosciuto: non va mai inviato
 *                           all'LLM
 * @param failureReason      motivo dell'errore se lo stato è FAILED o FORWARDING_FAILED, altrimenti
 *                           {@code null}
 * @param extractedText      testo estratto e già anonimizzato, {@code null} prima di EXTRACTED
 * @param interpretationJson risultato dell'Interpretazione, {@code null} prima di INTERPRETED
 * @param outcome            risultato della Validazione, {@code null} finché non c'è
 * @param forwardingAttempts invii già tentati, riusciti o no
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
        Outcome outcome,
        int forwardingAttempts) {
}
