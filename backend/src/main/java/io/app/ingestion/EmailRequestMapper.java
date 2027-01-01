package io.app.ingestion;

import io.app.core.Channel;
import io.app.core.NewAttachment;
import io.app.core.NewRequest;
import java.util.List;
import java.util.Objects;

/**
 * Converte un {@link IncomingEmail} nel DTO {@link NewRequest} del nucleo comune.
 */
final class EmailRequestMapper {

    private EmailRequestMapper() {
    }

    static NewRequest toNewRequest(IncomingEmail email, String customerId) {
        Objects.requireNonNull(email, "email");
        List<NewAttachment> attachments = email.attachmentErrors().isEmpty()
                ? email.attachments().stream()
                        .map(attachment -> new NewAttachment(
                                attachment.fileName(),
                                attachment.contentType(),
                                attachment.content()))
                        .toList()
                : List.of();

        return new NewRequest(
                Channel.EMAIL,
                email.messageId(),
                email.sender(),
                customerId,
                email.receivedAt(),
                composeContent(email.subject(), email.bodyText()),
                attachments);
    }

    // TODO(ingestion-subject): spostare l'oggetto dell'e-mail (subject) in un campo dedicato
    // di io.app.core.NewRequest e io.app.core.Request quando il contratto del nucleo comune
    // verrà esteso, evitando di concatenarlo al corpo del messaggio in content.
    static String composeContent(String subject, String bodyText) {
        String cleanSubject = subject == null ? "" : subject.strip();
        String cleanBody = bodyText == null ? "" : bodyText.strip();
        if (cleanSubject.isEmpty()) {
            return cleanBody;
        }
        if (cleanBody.isEmpty()) {
            return "Oggetto: " + cleanSubject;
        }
        return "Oggetto: " + cleanSubject + "\n\n" + cleanBody;
    }
}
