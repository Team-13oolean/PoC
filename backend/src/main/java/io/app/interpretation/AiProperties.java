package io.app.interpretation;

import java.time.Duration;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Accesso al modello, un endpoint compatibile con OpenAI.
 *
 * @param timeout            tempo massimo di una chiamata, senza l'attesa del proprio turno
 * @param maxAttempts        tentativi totali per ogni chiamata, compreso il primo
 * @param maxConcurrentCalls chiamate in corso nello stesso momento; le altre aspettano il turno
 * @param itemCodeFormat     formato dei codici articolo, spiegato a parole per il modello
 */
@Validated
@ConfigurationProperties("app.ai")
public record AiProperties(
        @NotBlank String baseUrl,
        String apiKey,
        @NotBlank String modelName,
        double temperature,
        @NotNull Duration timeout,
        @Min(1) int maxAttempts,
        @Min(1) int maxConcurrentCalls,
        @NotBlank String itemCodeFormat) {
}
