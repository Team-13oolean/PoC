package io.app.validation;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.app.shared.ErrorCode;
import io.app.shared.ExtractedTicket;
import io.app.shared.Outcome;
import io.app.shared.OutcomeError;
import io.app.shared.OutcomeStatus;
import io.app.shared.OutcomeType;
import io.app.shared.RequestData;
import io.app.validation.text.ItemCodeNormalizer;
import io.app.validation.text.OrderReference;
import io.app.validation.text.Reading;

/** Controlla una richiesta di assistenza. */
class TicketValidator {

    private final ItemCodeNormalizer itemCodes;
    private final OrderReference orderReferences;

    TicketValidator(ItemCodeNormalizer itemCodes, OrderReference orderReferences) {
        this.itemCodes = itemCodes;
        this.orderReferences = orderReferences;
    }

    Outcome validate(RequestData request, ExtractedTicket ticket) {
        if (ValidationService.isBlank(ticket.description())) {
            return new Outcome(OutcomeType.ASSISTENZA, OutcomeStatus.NON_RIUSCITA, null,
                    List.of(error("descrizione", ErrorCode.DESCRIZIONE_ASSENTE,
                            "Descrizione del problema mancante", null)), List.of());
        }

        String text = request.text();
        List<OutcomeError> errors = new ArrayList<>();

        String subject = null;
        if (ValidationService.isBlank(ticket.subject())) {
            errors.add(error("oggetto", ErrorCode.OGGETTO_ASSENTE, "Oggetto mancante", null));
        } else {
            subject = withKnownPlaceholders("oggetto", ticket.subject(), text, errors);
        }
        String description =
                withKnownPlaceholders("descrizione", ticket.description(), text, errors);

        String orderReference = ticket.orderReference();
        if (!orderReferences.isValid(orderReference, text)) {
            errors.add(error("riferimentoOrdine", ErrorCode.RIFERIMENTO_ORDINE_ASSENTE,
                    "Numero d'ordine mancante o non riconosciuto nel testo", orderReference));
            orderReference = null;
        }

        String itemCode = null;
        String itemCodeText = ValidationService.isBlank(ticket.itemCodeText())
                ? ticket.itemCode() : ticket.itemCodeText();
        if (!ValidationService.isBlank(itemCodeText)) {
            Reading<String> reading = itemCodes.read(itemCodeText, text)
                    .confirm(ticket.itemCode(), ErrorCode.CODICE_DISCORDANTE);
            if (!reading.isValid()) {
                errors.add(error("codiceArticolo", reading.error(),
                        "Codice articolo indicato ma non affidabile", itemCodeText));
            }
            itemCode = reading.value();
        }

        ObjectNode json = JsonNodeFactory.instance.objectNode()
                .put("idRichiesta", request.requestId())
                .put("tipo", OutcomeType.ASSISTENZA.name())
                .put("cliente", request.customerId())
                .put("oggetto", subject)
                .put("descrizione", description)
                .put("riferimentoOrdine", orderReference)
                .put("codiceArticolo", itemCode);
        return new Outcome(OutcomeType.ASSISTENZA,
                errors.isEmpty() ? OutcomeStatus.VALIDATA : OutcomeStatus.DA_VERIFICARE,
                json, List.copyOf(errors), List.of());
    }

    private static String withKnownPlaceholders(String field, String value, String text,
            List<OutcomeError> errors) {
        if (Placeholders.allExist(value, text)) {
            return value;
        }
        errors.add(error(field, ErrorCode.SEGNAPOSTO_INESISTENTE,
                "Contiene un segnaposto non presente nel testo", value));
        return null;
    }

    private static OutcomeError error(String field, ErrorCode code, String message,
            String readValue) {
        return new OutcomeError(field, null, code, message, readValue);
    }
}
