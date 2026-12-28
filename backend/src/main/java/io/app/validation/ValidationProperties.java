package io.app.validation;

import java.util.List;
import java.util.regex.Pattern;

import io.app.shared.OutcomeStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Regole configurabili della validazione.
 *
 * @param otherOutcome        stato dei messaggi OTHER
 * @param knownUnits          unità di misura riconosciute accanto a una quantità
 * @param wordsBeforeQuantity parole che possono precedere una quantità
 * @param wordsAfterQuantity  parole che possono seguirla
 * @param orderWords          parole che introducono un numero d'ordine
 * @param addressPlaceholder  forma dei segnaposto che indicano un indirizzo
 */
@Validated
@ConfigurationProperties("app.validation")
public record ValidationProperties(
        @NotNull OutcomeStatus otherOutcome,
        @NotNull @Valid ItemCode itemCode,
        @NotEmpty List<@NotBlank String> knownUnits,
        @NotEmpty List<@NotBlank String> wordsBeforeQuantity,
        @NotEmpty List<@NotBlank String> wordsAfterQuantity,
        @NotEmpty List<@NotBlank String> orderWords,
        @NotNull Pattern addressPlaceholder) {

    @AssertTrue(message = "other-outcome non può essere VALIDATED")
    public boolean isOtherOutcomeAllowed() {
        return otherOutcome != OutcomeStatus.VALIDATED;
    }

    /**
     * Formato dei codici articolo.
     *
     * @param format applicato dopo aver tolto spazi e separatori
     * @param output forma finale, con i gruppi di {@code format}
     */
    public record ItemCode(@NotNull Pattern format, @NotBlank String output) {
    }
}
