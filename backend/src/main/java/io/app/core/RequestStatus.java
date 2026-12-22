package io.app.core;

import java.util.EnumSet;
import java.util.Set;

/** Stato di una richiesta e passaggi ammessi. */
public enum RequestStatus {
    RECEIVED,
    EXTRACTED,
    INTERPRETED,
    VALIDATED,
    FORWARDED,
    FAILED,
    FORWARDING_FAILED;

    /** Stati raggiungibili da questo. */
    public Set<RequestStatus> allowedNext() {
        return switch (this) {
            case RECEIVED -> EnumSet.of(EXTRACTED, FAILED);
            case EXTRACTED -> EnumSet.of(INTERPRETED, FAILED);
            case INTERPRETED -> EnumSet.of(VALIDATED, FAILED);
            // Un nuovo tentativo di inoltro può riuscire o fallire di nuovo
            case VALIDATED, FORWARDING_FAILED -> EnumSet.of(FORWARDED, FORWARDING_FAILED);
            case FORWARDED, FAILED -> EnumSet.noneOf(RequestStatus.class);
        };
    }

    public boolean canMoveTo(RequestStatus next) {
        return allowedNext().contains(next);
    }

    /** Vero se la richiesta non deve più essere lavorata. */
    public boolean isFinal() {
        return allowedNext().isEmpty();
    }
}
