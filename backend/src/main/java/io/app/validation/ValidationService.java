package io.app.validation;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import io.app.shared.ErrorCode;
import io.app.shared.ExtractionFailure;
import io.app.shared.Interpretation;
import io.app.shared.Outcome;
import io.app.shared.OutcomeError;
import io.app.shared.OutcomeStatus;
import io.app.shared.OutcomeType;
import io.app.shared.RequestData;
import io.app.validation.text.ItemCodeNormalizer;
import io.app.validation.text.OrderReference;
import io.app.validation.text.QuantityFinder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;

/** Controlla ciò che l'LLM ha letto e produce da uno a tre esiti. Non chiama mai l'LLM. */
@Service
public class ValidationService {

    private static final Logger log = LoggerFactory.getLogger(ValidationService.class);

    private final OutcomeStatus otherOutcome;
    private final OrderValidator orders;
    private final TicketValidator tickets;
    private final OutcomeSchemas schemas;

    public ValidationService(ValidationProperties properties, OutcomeSchemas schemas) {
        var itemCodes = new ItemCodeNormalizer(
                properties.itemCode().format(), properties.itemCode().output());
        this.otherOutcome = properties.otherOutcome();
        var quantities = new QuantityFinder(itemCodes, properties.knownUnits(),
                properties.wordsBeforeQuantity(), properties.wordsAfterQuantity());
        this.orders = new OrderValidator(itemCodes, quantities, properties.addressPlaceholder());
        this.tickets = new TicketValidator(itemCodes,
                new OrderReference(properties.orderWords(), properties.knownUnits(), itemCodes));
        this.schemas = schemas;
    }

    public List<Outcome> validate(RequestData request, Interpretation interpretation) {
        List<Outcome> outcomes = new ArrayList<>();
        if (interpretation.order() != null) {
            List<OutcomeError> missing = requestErrors(request, OutcomeType.ORDINE);
            outcomes.addAll(missing.isEmpty()
                    ? orders.validate(request, interpretation.order())
                    : List.of(failed(OutcomeType.ORDINE, missing)));
        }
        if (interpretation.ticket() != null) {
            List<OutcomeError> missing = requestErrors(request, OutcomeType.ASSISTENZA);
            outcomes.add(missing.isEmpty()
                    ? tickets.validate(request, interpretation.ticket())
                    : failed(OutcomeType.ASSISTENZA, missing));
        }
        for (ExtractionFailure failure
                : Objects.requireNonNullElse(interpretation.failures(), List.<ExtractionFailure>of())) {
            outcomes.add(failed(failure.type(), List.of(new OutcomeError(null, null,
                    ErrorCode.ERRORE_TECNICO_LLM, failure.reason(), null))));
        }
        if (outcomes.isEmpty()) {
            outcomes.add(other(request, interpretation.otherReason()));
        }

        List<Outcome> result = outcomes.stream()
                .map(this::checkSchema)
                .map(outcome -> withUnhandledPart(outcome, interpretation.unhandledPart()))
                .toList();
        result.forEach(outcome -> log(request, outcome));
        return result;
    }

    private static List<OutcomeError> requestErrors(RequestData request, OutcomeType type) {
        List<OutcomeError> errors = new ArrayList<>();
        if (isBlank(request.requestId())) {
            errors.add(new OutcomeError("idRichiesta", null, ErrorCode.ID_RICHIESTA_ASSENTE,
                    "ID della richiesta mancante", null));
        }
        if (type != OutcomeType.ALTRO && isBlank(request.customerId())) {
            errors.add(new OutcomeError("cliente", null, ErrorCode.CLIENTE_ASSENTE,
                    "ID del cliente mancante", null));
        }
        if (isBlank(request.text())) {
            errors.add(new OutcomeError(null, null, ErrorCode.TESTO_VUOTO,
                    "Testo del messaggio mancante", null));
        }
        return errors;
    }

    /** Un messaggio che non è né ordine né assistenza: nessun JSON, il motivo va negli avvisi. */
    private Outcome other(RequestData request, String reason) {
        List<OutcomeError> missing = requestErrors(request, OutcomeType.ALTRO);
        String warning = isBlank(reason) ? "Intenzione non determinabile" : reason;
        return new Outcome(OutcomeType.ALTRO,
                missing.isEmpty() ? otherOutcome : OutcomeStatus.NON_RIUSCITA,
                null, missing, List.of(warning));
    }

    private static Outcome failed(OutcomeType type, List<OutcomeError> errors) {
        return new Outcome(type, OutcomeStatus.NON_RIUSCITA, null, errors, List.of());
    }

    /** Se un JSON corretto nel contenuto non rispetta lo schema, il difetto è nel nostro codice. */
    private Outcome checkSchema(Outcome outcome) {
        if (outcome.status() != OutcomeStatus.VALIDATA) {
            return outcome;
        }
        List<OutcomeError> errors = schemas.validate(outcome.type(), outcome.json());
        return errors.isEmpty() ? outcome : new Outcome(outcome.type(),
                OutcomeStatus.DA_VERIFICARE, outcome.json(), errors, outcome.warnings());
    }

    private static Outcome withUnhandledPart(Outcome outcome, String unhandledPart) {
        if (isBlank(unhandledPart)) {
            return outcome;
        }
        List<String> warnings = new ArrayList<>(outcome.warnings());
        warnings.add("Parte del messaggio non gestita: " + unhandledPart);
        return new Outcome(outcome.type(), outcome.status(), outcome.json(), outcome.errors(),
                List.copyOf(warnings));
    }

    private static void log(RequestData request, Outcome outcome) {
        log.info("Richiesta {}: {} {}", request.requestId(), outcome.type(), outcome.status());
        for (OutcomeError error : outcome.errors()) {
            log.warn("Richiesta {}: {} campo={} riga={} codice={} valore={} - {}",
                    request.requestId(), outcome.type(), error.field(), error.line(), error.code(),
                    error.readValue(), error.message());
        }
    }

    static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
