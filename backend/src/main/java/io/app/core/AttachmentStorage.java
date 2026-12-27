package io.app.core;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** Salva gli allegati su disco, in una cartella per ogni richiesta. */
@Component
class AttachmentStorage {

    private final Path baseDir;

    /** Riceve una stringa: un parametro Path verrebbe cercato da Spring tra le risorse web. */
    AttachmentStorage(@Value("${app.core.cartella-allegati}") String baseDir) {
        this.baseDir = Path.of(baseDir).toAbsolutePath().normalize();
    }

    /** @throws UncheckedIOException se un file non si riesce a scrivere */
    List<Attachment> save(UUID requestId, List<NewAttachment> attachments) {
        List<Attachment> saved = new ArrayList<>();
        try {
            for (NewAttachment attachment : attachments) {
                Path dir = Files.createDirectories(baseDir.resolve(requestId.toString()));
                Path file = dir.resolve(saved.size() + 1 + extension(attachment.fileName()));
                Files.write(file, attachment.content());
                saved.add(new Attachment(attachment.fileName(), attachment.contentType(), file));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Allegati non salvati per la richiesta " + requestId, e);
        }
        return List.copyOf(saved);
    }

    /**
     * Del nome originale si usa solo l'estensione: arriva dall'esterno e potrebbe contenere un
     * percorso (es. {@code ../../file}) che porta fuori dalla cartella.
     */
    private static String extension(String fileName) {
        String extension = StringUtils.getFilenameExtension(fileName);
        return extension != null && extension.matches("[A-Za-z0-9]{1,10}") ? "." + extension : "";
    }
}
