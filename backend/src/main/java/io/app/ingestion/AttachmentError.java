package io.app.ingestion;

import java.util.Objects;

/**
 * Anomalia rilevata su un allegato (formato non supportato, file vuoto, troppo grande o illeggibile).
 */
public record AttachmentError(
        String fileName,
        String contentType,
        String reason) {

    public AttachmentError {
        Objects.requireNonNull(fileName, "fileName");
        Objects.requireNonNull(contentType, "contentType");
        Objects.requireNonNull(reason, "reason");
    }
}
