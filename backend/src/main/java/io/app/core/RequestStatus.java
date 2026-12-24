package io.app.core;

import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;

/**
 * Stato di una richiesta e passaggi ammessi. Dalla Validazione in poi lo stato riassume quelli dei
 * singoli esiti (vedi {@link #fromOutcomes}).
 */
public enum RequestStatus {
    RICEVUTA,
    ESTRATTA,
    INTERPRETATA,
    VALIDATA,
    DA_VERIFICARE,
    INOLTRATA,
    NON_RIUSCITA,
    INOLTRO_FALLITO;

    /** Stato che riassume gli esiti: vale il primo caso presente, nell'ordine in cui è scritto. */
    public static RequestStatus fromOutcomes(Collection<OutcomeStatus> outcomes) {
        if (outcomes.isEmpty()) {
            throw new IllegalArgumentException("Serve almeno un esito");
        }
        if (outcomes.contains(OutcomeStatus.INOLTRO_FALLITO)) {
            return INOLTRO_FALLITO;
        }
        if (outcomes.contains(OutcomeStatus.VALIDATA)) {
            return VALIDATA;
        }
        if (outcomes.contains(OutcomeStatus.INOLTRATA)) {
            return INOLTRATA;
        }
        if (outcomes.contains(OutcomeStatus.DA_VERIFICARE)) {
            return DA_VERIFICARE;
        }
        return NON_RIUSCITA;
    }

    /** Stati raggiungibili da questo. */
    public Set<RequestStatus> allowedNext() {
        return switch (this) {
            case RICEVUTA -> EnumSet.of(ESTRATTA, NON_RIUSCITA);
            case ESTRATTA -> EnumSet.of(INTERPRETATA, NON_RIUSCITA);
            // Tornare a INTERPRETATA è una rielaborazione: il nuovo risultato sostituisce il vecchio
            case INTERPRETATA -> EnumSet.of(INTERPRETATA, VALIDATA, DA_VERIFICARE, NON_RIUSCITA);
            case DA_VERIFICARE -> EnumSet.of(INTERPRETATA);
            // Resta VALIDATA se, inoltrato un esito, ne rimangono altri da inviare
            case VALIDATA -> EnumSet.of(VALIDATA, INTERPRETATA, INOLTRATA, INOLTRO_FALLITO);
            // Per ritentare si torna VALIDATA. Resta INOLTRO_FALLITO se si invia un altro esito
            // mentre uno è ancora fallito
            case INOLTRO_FALLITO -> EnumSet.of(VALIDATA, INOLTRO_FALLITO);
            case INOLTRATA, NON_RIUSCITA -> EnumSet.noneOf(RequestStatus.class);
        };
    }

    public boolean canMoveTo(RequestStatus next) {
        return allowedNext().contains(next);
    }

    /**
     * Vero se da questo stato non si va più avanti. DA_VERIFICARE non è finale perché si può
     * rielaborare, ma la pipeline non lo riprende da sola.
     */
    public boolean isFinal() {
        return allowedNext().isEmpty();
    }
}
