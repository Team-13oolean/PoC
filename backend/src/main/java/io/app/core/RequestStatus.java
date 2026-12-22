package io.app.core;

import java.util.EnumSet;
import java.util.Set;

/** Stato di una richiesta e passaggi ammessi. */
public enum RequestStatus {
    RICEVUTA,
    ESTRATTA,
    INTERPRETATA,
    VALIDATA,
    INOLTRATA,
    NON_RIUSCITA,
    INOLTRO_FALLITO;

    /** Stati raggiungibili da questo. */
    public Set<RequestStatus> allowedNext() {
        return switch (this) {
            case RICEVUTA -> EnumSet.of(ESTRATTA, NON_RIUSCITA);
            case ESTRATTA -> EnumSet.of(INTERPRETATA, NON_RIUSCITA);
            case INTERPRETATA -> EnumSet.of(VALIDATA, NON_RIUSCITA);
            // Un nuovo tentativo di inoltro può riuscire o fallire di nuovo
            case VALIDATA, INOLTRO_FALLITO -> EnumSet.of(INOLTRATA, INOLTRO_FALLITO);
            case INOLTRATA, NON_RIUSCITA -> EnumSet.noneOf(RequestStatus.class);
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
