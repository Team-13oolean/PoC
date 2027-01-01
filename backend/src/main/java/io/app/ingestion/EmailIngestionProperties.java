package io.app.ingestion;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Configurazione esternalizzata della casella e-mail monitorata dal modulo di acquisizione.
 */
@Validated
@ConfigurationProperties("app.ingestion.mail")
public record EmailIngestionProperties(
        boolean enabled,
        @NotBlank String protocol,
        @NotBlank String host,
        @Min(1) @Max(65535) int port,
        String username,
        String password,
        @NotBlank String folder,
        @NotNull Duration initialDelay,
        @NotNull Duration pollInterval,
        @NotNull Duration connectTimeout,
        @NotNull Duration readTimeout,
        @Min(1) long maxAttachmentBytes,
        @NotEmpty List<String> allowedContentTypes) {

    public EmailIngestionProperties {
        protocol = protocol == null ? null : protocol.strip().toLowerCase(Locale.ROOT);
        folder = folder == null ? null : folder.strip();
        allowedContentTypes = allowedContentTypes == null
                ? List.of()
                : allowedContentTypes.stream()
                        .filter(type -> type != null && !type.isBlank())
                        .map(EmailIngestionProperties::normalizeMimeType)
                        .distinct()
                        .toList();
    }

    /** Vero se il protocollo configurato è IMAP o IMAPS. */
    public boolean isImap() {
        return "imap".equals(protocol) || "imaps".equals(protocol);
    }

    /** Vero se il protocollo configurato richiede SSL/TLS diretto. */
    public boolean isSsl() {
        return "imaps".equals(protocol) || "pop3s".equals(protocol);
    }

    /**
     * Risolve il MIME type effettivo di un allegato, ripulendo i parametri MIME e gestendo
     * il caso comune in cui un PDF o un'immagine venga inviata come {@code application/octet-stream}.
     */
    public String resolveEffectiveContentType(String rawContentType, String fileName) {
        String normalized = normalizeMimeType(rawContentType);
        if (normalized.isEmpty() || "application/octet-stream".equals(normalized)) {
            String inferred = inferFromExtension(fileName);
            if (!inferred.isEmpty()) {
                return inferred;
            }
        }
        return normalized.isEmpty() ? "application/octet-stream" : normalized;
    }

    /** Vero se il formato dell'allegato rientra tra i MIME type configurati come ammessi. */
    public boolean isContentTypeAllowed(String rawContentType, String fileName) {
        String effectiveType = resolveEffectiveContentType(rawContentType, fileName);
        return allowedContentTypes.contains(effectiveType);
    }

    static String normalizeMimeType(String rawContentType) {
        if (rawContentType == null) {
            return "";
        }
        int semicolonIndex = rawContentType.indexOf(';');
        String base = semicolonIndex >= 0 ? rawContentType.substring(0, semicolonIndex) : rawContentType;
        return base.strip().toLowerCase(Locale.ROOT);
    }

    private static String inferFromExtension(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            return "";
        }
        String lowerName = fileName.strip().toLowerCase(Locale.ROOT);
        if (lowerName.endsWith(".pdf")) {
            return "application/pdf";
        }
        if (lowerName.endsWith(".png")) {
            return "image/png";
        }
        if (lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        if (lowerName.endsWith(".tif") || lowerName.endsWith(".tiff")) {
            return "image/tiff";
        }
        return "";
    }
}
