package io.app.core;

import java.util.List;
import java.util.UUID;

/**
 * Un esito salvato. Una richiesta ne ha da uno a tre, anche due dello stesso tipo (ordine diviso).
 *
 * @param json               JSON finale, {@code null} per OTHER e quando non ci sono dati utili
 * @param forwardingError    motivo dell'ultimo inoltro fallito, {@code null} se non è mai successo
 * @param forwardingAttempts invii già tentati, riusciti o no
 */
public record Outcome(
    UUID id,
    OutcomeType type,
    OutcomeStatus status,
    String json,
    List<OutcomeError> errors,
    List<String> warnings,
    String forwardingError,
    int forwardingAttempts) {

    /**
     * Vero se l'inoltro è fallito e restano tentativi. Raggiunto il massimo, l'esito resta
     * FORWARDING_FAILED e il sistema non lo ritenta più da solo.
     *
     * @param maxAttempts massimo di invii, compreso il primo
     */
    public boolean canBeRetried(int maxAttempts) {
        return status == OutcomeStatus.FORWARDING_FAILED && forwardingAttempts < maxAttempts;
    }
}
