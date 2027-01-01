package io.app.ingestion;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Rappresentazione interna di un'e-mail letta dalla casella di posta.
 *
 * <p>Mantiene separati {@code subject} e {@code bodyText} così da rendere immediato un futuro
 * passaggio dell'oggetto in un campo dedicato del contratto {@code io.app.core}.
 */
public record IncomingEmail(
        String messageId,
        String sender,
        String subject,
        String bodyText,
        Instant receivedAt,
        List<IncomingAttachment> attachments,
        List<AttachmentError> attachmentErrors) {

    public IncomingEmail {
        Objects.requireNonNull(messageId, "messageId");
        Objects.requireNonNull(sender, "sender");
        Objects.requireNonNull(receivedAt, "receivedAt");
        subject = Objects.requireNonNullElse(subject, "");
        bodyText = Objects.requireNonNullElse(bodyText, "");
        attachments = attachments == null ? List.of() : List.copyOf(attachments);
        attachmentErrors = attachmentErrors == null ? List.of() : List.copyOf(attachmentErrors);
    }
}
