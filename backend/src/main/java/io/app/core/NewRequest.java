package io.app.core;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Richiesta appena ricevuta da un canale, ancora da registrare.
 *
 * @param externalMessageId ID del messaggio nel canale (Message-ID per le e-mail, ID del messaggio
 *                          per WhatsApp): insieme al canale serve a scartare i duplicati
 * @param sender            indirizzo e-mail o numero di telefono del mittente
 * @param customerId        ID del cliente in anagrafica (es. CLI-001), {@code null} se il mittente
 *                          non è riconosciuto
 * @param content           testo del messaggio, vuoto se non c'è (es. vocale)
 */
public record NewRequest(
    Channel channel,
    String externalMessageId,
    String sender,
    String customerId,
    Instant receivedAt,
    String content,
    List<NewAttachment> attachments) {

    public NewRequest {
        Objects.requireNonNull(channel, "channel");
        Objects.requireNonNull(externalMessageId, "externalMessageId");
        Objects.requireNonNull(sender, "sender");
        Objects.requireNonNull(receivedAt, "receivedAt");
        content = Objects.requireNonNullElse(content, "");
        attachments = List.copyOf(attachments);
    }
}
