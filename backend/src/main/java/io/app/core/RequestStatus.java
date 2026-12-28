package io.app.core;

import java.util.EnumSet;
import java.util.Set;

/** Stato di una richiesta e passaggi ammessi. */
public enum RequestStatus {
    RECEIVED,
    EXTRACTED,
    INTERPRETED,
    /** Dati completi e corretti, pronti per l'inoltro. */
    VALIDATED,
    /** Dati utili ma incompleti o dubbi: serve una persona. */
    NEEDS_REVIEW,
    FORWARDED,
    /** Nessun dato utile, oppure errore non recuperato. */
    FAILED,
    /** Dati corretti ma non consegnati: si può ritentare. */
    FORWARDING_FAILED;

    /** Stati raggiungibili da questo. */
    public Set<RequestStatus> allowedNext() {
        return switch (this) {
            case RECEIVED -> EnumSet.of(EXTRACTED, FAILED);
            case EXTRACTED -> EnumSet.of(INTERPRETED, FAILED);
            case INTERPRETED -> EnumSet.of(VALIDATED, NEEDS_REVIEW, FAILED);
            case VALIDATED -> EnumSet.of(FORWARDED, FORWARDING_FAILED);
            // Per ritentare si torna VALIDATED: si inoltra sempre e solo da lì
            case FORWARDING_FAILED -> EnumSet.of(VALIDATED);
            case NEEDS_REVIEW, FORWARDED, FAILED -> EnumSet.noneOf(RequestStatus.class);
        };
    }

    public boolean canMoveTo(RequestStatus next) {
        return allowedNext().contains(next);
    }

    /** Vero se da questo stato non si va più avanti. */
    public boolean isFinal() {
        return allowedNext().isEmpty();
    }
}
