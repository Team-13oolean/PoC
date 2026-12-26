package io.app.core;

/** Allegato ricevuto da un canale: il core decide dove salvarlo. */
public record NewAttachment(
    String fileName,
    String contentType,
    byte[] content) {
}
