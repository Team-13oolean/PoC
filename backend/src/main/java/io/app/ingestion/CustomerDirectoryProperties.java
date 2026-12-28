package io.app.ingestion;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Configurazione del servizio REST di anagrafica contatti usato dall'acquisizione
 * per risolvere il codice cliente dal mittente.
 */
@Validated
@ConfigurationProperties("app.ingestion.anagrafica")
public record CustomerDirectoryProperties(
        @NotBlank String baseUrl,
        @NotNull Duration timeout) {
}
