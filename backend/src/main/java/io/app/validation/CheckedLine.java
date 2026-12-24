package io.app.validation;

import java.util.List;

import io.app.shared.OutcomeError;

/**
 * Riga d'ordine controllata: un campo che non ha superato il controllo è {@code null}.
 *
 * @param number posizione nell'ordine letto, da 1
 */
record CheckedLine(
        int number,
        Status status,
        String itemCode,
        Integer quantity,
        String unitOfMeasure,
        String sourceText,
        String description,
        List<OutcomeError> errors,
        List<String> warnings) {

    enum Status {
        VALID,
        /** Manca qualcosa, ma una persona può completarla. */
        TO_VERIFY,
        /** Né codice né quantità. */
        UNRECOVERABLE
    }
}
