package io.app.core;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Fotografia di una richiesta registrata. Per modificarla si usa {@link RequestService}.
 *
 * @param failureReason motivo in NON_RIUSCITA o INOLTRO_FALLITO, altrimenti {@code null}
 * @param extractedText testo estratto, {@code null} prima di ESTRATTA
 * @param orderJson     ordine in formato JSON, {@code null} prima di INTERPRETATA
 */
public record Request(
        UUID id,
        Channel channel,
        String externalMessageId,
        String sender,
        Instant receivedAt,
        String content,
        List<Attachment> attachments,
        RequestStatus status,
        String failureReason,
        String extractedText,
        String orderJson) {
}
