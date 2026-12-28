package io.app.ingestion;

import jakarta.mail.Address;
import jakarta.mail.BodyPart;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeUtility;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * Parser MIME per convertire un {@link MimeMessage} di Jakarta Mail in {@link IncomingEmail},
 * estraendo mittente, {@code Message-ID}, oggetto, testo e allegati ammessi o eventuali anomalie.
 */
public class MimeEmailParser {

    private static final String UNKNOWN_SENDER = "unknown@invalid.local";
    private static final int READ_BUFFER_SIZE = 8192;

    private final EmailIngestionProperties properties;
    private final Clock clock;

    public MimeEmailParser(EmailIngestionProperties properties, Clock clock) {
        this.properties = Objects.requireNonNull(properties, "properties");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Analizza un messaggio MIME e restituisce il corrispondente {@link IncomingEmail}.
     */
    public IncomingEmail parse(MimeMessage message) throws MessagingException {
        Objects.requireNonNull(message, "message");
        String sender = extractSender(message);
        String subject = extractSubject(message);
        Instant receivedAt = extractReceivedAt(message);
        String messageId = extractMessageId(message, sender, subject, receivedAt);

        BodyAccumulator body = new BodyAccumulator();
        List<IncomingAttachment> attachments = new ArrayList<>();
        List<AttachmentError> attachmentErrors = new ArrayList<>();

        collectParts(message, body, attachments, attachmentErrors);

        return new IncomingEmail(
                messageId,
                sender,
                subject,
                body.resolveText(),
                receivedAt,
                attachments,
                attachmentErrors);
    }

    private String extractSender(MimeMessage message) throws MessagingException {
        Address[] from = message.getFrom();
        if (from == null || from.length == 0 || from[0] == null) {
            String rawFrom = message.getHeader("From", ",");
            if (rawFrom != null && !rawFrom.isBlank()) {
                from = InternetAddress.parseHeader(rawFrom, true);
            }
        }
        if (from == null || from.length == 0 || from[0] == null) {
            return UNKNOWN_SENDER;
        }
        Address first = from[0];
        String address = first instanceof InternetAddress internetAddress
                ? internetAddress.getAddress()
                : first.toString();
        if (address == null || address.isBlank()) {
            return UNKNOWN_SENDER;
        }
        return address.strip();
    }

    private String extractSubject(MimeMessage message) throws MessagingException {
        String rawSubject = message.getSubject();
        if (rawSubject == null) {
            return "";
        }
        return decodeHeaderText(rawSubject).strip();
    }

    private Instant extractReceivedAt(MimeMessage message) throws MessagingException {
        Date receivedDate = message.getReceivedDate();
        if (receivedDate != null) {
            return receivedDate.toInstant();
        }
        Date sentDate = message.getSentDate();
        if (sentDate != null) {
            return sentDate.toInstant();
        }
        return clock.instant();
    }

    private String extractMessageId(
            MimeMessage message,
            String sender,
            String subject,
            Instant receivedAt) throws MessagingException {
        String rawMessageId = message.getMessageID();
        if (rawMessageId != null && !rawMessageId.isBlank()) {
            return rawMessageId.strip();
        }
        // Fallback deterministico per messaggi privi di header Message-ID RFC 5322
        int size = message.getSize();
        String seed = sender + "|" + subject + "|" + receivedAt + "|" + size;
        return "<synthetic-sha256-" + sha256Hex(seed) + ">";
    }

    private void collectParts(
            Part part,
            BodyAccumulator body,
            List<IncomingAttachment> attachments,
            List<AttachmentError> errors) {
        try {
            if (part.isMimeType("multipart/*")) {
                Object content = part.getContent();
                if (!(content instanceof Multipart multipart)) {
                    errors.add(new AttachmentError(
                            "messaggio",
                            EmailIngestionProperties.normalizeMimeType(part.getContentType()),
                            "Contenuto multipart non leggibile"));
                    return;
                }
                if (part.isMimeType("multipart/alternative")) {
                    BodyAccumulator alternativeBody = new BodyAccumulator();
                    for (int i = 0; i < multipart.getCount(); i++) {
                        BodyPart bodyPart = multipart.getBodyPart(i);
                        collectParts(bodyPart, alternativeBody, attachments, errors);
                    }
                    String preferred = alternativeBody.resolveText();
                    if (!preferred.isEmpty()) {
                        body.appendPlain(preferred);
                    }
                    return;
                }
                for (int i = 0; i < multipart.getCount(); i++) {
                    BodyPart bodyPart = multipart.getBodyPart(i);
                    collectParts(bodyPart, body, attachments, errors);
                }
                return;
            }

            if (isAttachmentPart(part)) {
                handleAttachment(part, attachments, errors);
                return;
            }

            if (part.isMimeType("text/plain")) {
                body.appendPlain(readPartText(part));
            } else if (part.isMimeType("text/html")) {
                body.appendHtml(readPartText(part));
            }
        } catch (IOException | MessagingException e) {
            String fileName = safeFileName(part);
            String contentType = safeContentType(part);
            errors.add(new AttachmentError(
                    fileName,
                    contentType,
                    "Contenuto o allegato non leggibile (" + fileName + "): " + e.getMessage()));
        }
    }

    private boolean isAttachmentPart(Part part) throws MessagingException {
        String disposition = part.getDisposition();
        if (Part.ATTACHMENT.equalsIgnoreCase(disposition)) {
            return true;
        }
        String fileName = part.getFileName();
        if (fileName != null && !fileName.isBlank()) {
            return true;
        }
        return !part.isMimeType("text/plain") && !part.isMimeType("text/html");
    }

    private void handleAttachment(
            Part part,
            List<IncomingAttachment> attachments,
            List<AttachmentError> errors) {
        String fileName = safeFileName(part);
        String rawContentType = safeContentType(part);
        String effectiveContentType = properties.resolveEffectiveContentType(rawContentType, fileName);

        if (!properties.isContentTypeAllowed(rawContentType, fileName)) {
            errors.add(new AttachmentError(
                    fileName,
                    effectiveContentType,
                    "Formato allegato non supportato (" + effectiveContentType + "): " + fileName));
            return;
        }

        try (InputStream inputStream = part.getInputStream()) {
            byte[] content = readBounded(inputStream, properties.maxAttachmentBytes());
            if (content == null) {
                errors.add(new AttachmentError(
                        fileName,
                        effectiveContentType,
                        "Allegato oltre la dimensione massima consentita ("
                                + properties.maxAttachmentBytes() + " byte): " + fileName));
                return;
            }
            if (content.length == 0) {
                errors.add(new AttachmentError(
                        fileName,
                        effectiveContentType,
                        "Allegato vuoto o non leggibile: " + fileName));
                return;
            }
            attachments.add(new IncomingAttachment(fileName, effectiveContentType, content));
        } catch (IOException | MessagingException e) {
            errors.add(new AttachmentError(
                    fileName,
                    effectiveContentType,
                    "Allegato non leggibile (" + fileName + "): " + e.getMessage()));
        }
    }

    private String readPartText(Part part) throws IOException, MessagingException {
        Object content = part.getContent();
        if (content instanceof String text) {
            return text;
        }
        if (content instanceof InputStream stream) {
            try (stream) {
                return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
        return content == null ? "" : content.toString();
    }

    private static byte[] readBounded(InputStream inputStream, long maxBytes) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[READ_BUFFER_SIZE];
        long total = 0;
        int read;
        while ((read = inputStream.read(buffer)) != -1) {
            total += read;
            if (total > maxBytes) {
                return null;
            }
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    private static String safeFileName(Part part) {
        try {
            String raw = part.getFileName();
            if (raw != null && !raw.isBlank()) {
                return decodeHeaderText(raw).strip();
            }
        } catch (MessagingException ignored) {
            // Fallback su nome generico se l'intestazione è corrotta
        }
        return "allegato";
    }

    private static String safeContentType(Part part) {
        try {
            String raw = part.getContentType();
            if (raw != null && !raw.isBlank()) {
                return raw;
            }
        } catch (MessagingException ignored) {
            // Fallback su binary generico se l'intestazione Content-Type è corrotta
        }
        return "application/octet-stream";
    }

    private static String decodeHeaderText(String value) {
        try {
            return MimeUtility.decodeText(value);
        } catch (UnsupportedEncodingException e) {
            return value;
        }
    }

    private static String stripHtml(String html) {
        return html
                .replaceAll("(?i)<br\\s*/?>", "\n")
                .replaceAll("(?i)</p\\s*>", "\n")
                .replaceAll("<[^>]+>", " ")
                .replaceAll("[ \\t\\x0B\\f\\r]+", " ")
                .replaceAll("\\n\\s+", "\n")
                .strip();
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Algoritmo SHA-256 non disponibile", e);
        }
    }

    private static final class BodyAccumulator {

        private final StringBuilder plain = new StringBuilder();
        private final StringBuilder html = new StringBuilder();

        void appendPlain(String text) {
            if (text == null || text.isBlank()) {
                return;
            }
            if (!plain.isEmpty()) {
                plain.append("\n");
            }
            plain.append(text.strip());
        }

        void appendHtml(String text) {
            if (text == null || text.isBlank()) {
                return;
            }
            if (!html.isEmpty()) {
                html.append("\n");
            }
            html.append(text.strip());
        }

        String resolveText() {
            if (!plain.isEmpty()) {
                return plain.toString().strip();
            }
            if (!html.isEmpty()) {
                return stripHtml(html.toString());
            }
            return "";
        }
    }
}
