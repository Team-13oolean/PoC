package io.app.demo;

import java.util.List;
import java.util.function.Consumer;

import io.app.interpretation.InterpretationFailedException;
import io.app.interpretation.InterpretationService;
import io.app.interpretation.LlmCall;
import io.app.shared.Outcome;
import io.app.shared.OutcomeError;
import io.app.shared.OutcomeStatus;
import io.app.shared.RequestData;
import io.app.validation.ValidationService;

/** Flusso completo di un messaggio: interpretazione, poi validazione. */
class MessageFlow {

    private final InterpretationService interpretation;
    private final ValidationService validation;

    MessageFlow(InterpretationService interpretation, ValidationService validation) {
        this.interpretation = interpretation;
        this.validation = validation;
    }

    /**
     * @param observer riceve le misure di ogni chiamata al modello
     * @return da uno a tre esiti. Se l'interpretazione non riesce, un solo esito {@code FAILED} senza
     *         tipo, perché non si sa che cosa chiedeva il messaggio
     */
    List<Outcome> process(RequestData request, Consumer<LlmCall> observer) {
        try {
            return validation.validate(request, interpretation.interpret(request.text(), observer));
        } catch (InterpretationFailedException e) {
            return List.of(new Outcome(null, OutcomeStatus.FAILED, null,
                    List.of(new OutcomeError(null, null, e.code(), e.getMessage(), null)), List.of()));
        }
    }
}
