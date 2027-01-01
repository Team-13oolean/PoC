package io.app.ingestion;

import java.util.Objects;

/**
 * Allegato valido estratto da un'e-mail prima della registrazione nel nucleo comune.
 */
public record IncomingAttachment(
        String fileName,
        String contentType,
        byte[] content) {

    public IncomingAttachment {
        Objects.requireNonNull(fileName, "fileName");
        Objects.requireNonNull(contentType, "contentType");
        Objects.requireNonNull(content, "content");
        content = content.clone();
    }

    @Override
    public byte[] content() {
        return content.clone();
    }
}
