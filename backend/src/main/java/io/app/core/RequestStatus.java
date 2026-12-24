package io.app.core;

import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;

/**
 * Stato di una richiesta e passaggi ammessi. Dalla Validazione in poi lo stato riassume quelli dei
 * singoli esiti (vedi {@link #fromOutcomes}).
 */
public enum RequestStatus {
    RECEIVED,
    EXTRACTED,
    INTERPRETED,
    VALIDATED,
    NEEDS_REVIEW,
    FORWARDED,
    FAILED,
    FORWARDING_FAILED;

    /** Stato che riassume gli esiti: vale il primo caso presente, nell'ordine in cui è scritto. */
    public static RequestStatus fromOutcomes(Collection<OutcomeStatus> outcomes) {
        if (outcomes.isEmpty()) {
            throw new IllegalArgumentException("Serve almeno un esito");
        }
        if (outcomes.contains(OutcomeStatus.FORWARDING_FAILED)) {
            return FORWARDING_FAILED;
        }
        if (outcomes.contains(OutcomeStatus.VALIDATED)) {
            return VALIDATED;
        }
        if (outcomes.contains(OutcomeStatus.FORWARDED)) {
            return FORWARDED;
        }
        if (outcomes.contains(OutcomeStatus.NEEDS_REVIEW)) {
            return NEEDS_REVIEW;
        }
        return FAILED;
    }

    /** Stati raggiungibili da questo. */
    public Set<RequestStatus> allowedNext() {
        return switch (this) {
            case RECEIVED -> EnumSet.of(EXTRACTED, FAILED);
            case EXTRACTED -> EnumSet.of(INTERPRETED, FAILED);
            // Tornare a INTERPRETED è una rielaborazione: il nuovo risultato sostituisce il vecchio
            case INTERPRETED -> EnumSet.of(INTERPRETED, VALIDATED, NEEDS_REVIEW, FAILED);
            case NEEDS_REVIEW -> EnumSet.of(INTERPRETED);
            // Resta VALIDATED se, inoltrato un esito, ne rimangono altri da inviare
            case VALIDATED -> EnumSet.of(VALIDATED, INTERPRETED, FORWARDED, FORWARDING_FAILED);
            // Per ritentare si torna VALIDATED. Resta FORWARDING_FAILED se si invia un altro esito
            // mentre uno è ancora fallito
            case FORWARDING_FAILED -> EnumSet.of(VALIDATED, FORWARDING_FAILED);
            case FORWARDED, FAILED -> EnumSet.noneOf(RequestStatus.class);
        };
    }

    public boolean canMoveTo(RequestStatus next) {
        return allowedNext().contains(next);
    }

    /**
     * Vero se da questo stato non si va più avanti. NEEDS_REVIEW non è finale perché si può
     * rielaborare, ma la pipeline non lo riprende da sola.
     */
    public boolean isFinal() {
        return allowedNext().isEmpty();
    }
}
