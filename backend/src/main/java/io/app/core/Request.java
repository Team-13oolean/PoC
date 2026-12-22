package io.app.core;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Fotografia di una richiesta registrata. Per modificarla si usa {@link RequestService}.
 *
 * @param failureReason motivo in FAILED o FORWARDING_FAILED, altrimenti {@code null}
 * @param extractedText testo estratto, {@code null} prima di EXTRACTED
 * @param orderJson     ordine in formato JSON, {@code null} prima di INTERPRETED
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
