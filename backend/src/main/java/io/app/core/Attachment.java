package io.app.core;

import java.nio.file.Path;

/** Allegato già salvato: il contenuto sta nel file indicato da {@code path}. */
public record Attachment(
    String fileName,
    String contentType,
    Path path) {
}
