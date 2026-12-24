package io.app.validation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.app.shared.ErrorCode;
import io.app.shared.ExtractedLine;
import io.app.shared.ExtractedOrder;
import io.app.shared.Outcome;
import io.app.shared.OutcomeError;
import io.app.shared.OutcomeStatus;
import io.app.shared.OutcomeType;
import io.app.shared.RequestData;
import io.app.validation.CheckedLine.Status;
import io.app.validation.text.ItemCodeNormalizer;
import io.app.validation.text.QuantityFinder;
import io.app.validation.text.Reading;
import io.app.validation.text.TextSearch;

/** Controlla le righe di un ordine e lo divide in due se solo alcune sono valide. */
class OrderValidator {

    private static final ExtractedLine EMPTY_LINE =
            new ExtractedLine(null, null, null, null, null, null);

    private final ItemCodeNormalizer itemCodes;
    private final QuantityFinder quantities;
    private final Pattern addressPlaceholder;

    OrderValidator(ItemCodeNormalizer itemCodes, QuantityFinder quantities,
            Pattern addressPlaceholder) {
        this.itemCodes = itemCodes;
        this.quantities = quantities;
        this.addressPlaceholder = addressPlaceholder;
    }

    /** @return uno o due esiti */
    List<Outcome> validate(RequestData request, ExtractedOrder order) {
        List<CheckedLine> lines = checkLines(request.text(), order);
        if (lines.isEmpty()) {
            return List.of(new Outcome(OutcomeType.ORDINE, OutcomeStatus.NON_RIUSCITA, null,
                    List.of(new OutcomeError("righe", null, ErrorCode.RIGHE_ASSENTI,
                            "Nessuna riga d'ordine trovata", null)), List.of()));
        }

        String address = ValidationService.isBlank(order.shippingAddress())
                ? null : order.shippingAddress();
        if (address != null && !isKnownAddress(address, request.text())) {
            // Riguarda tutto l'ordine: non si divide
            var error = new OutcomeError("spedizione.indirizzo", null,
                    ErrorCode.SEGNAPOSTO_INESISTENTE, "Indirizzo non riconosciuto o non presente nel testo", address);
            return List.of(rejected(request, lines, null, List.of(error)));
        }

        List<CheckedLine> valid = withStatus(lines, true);
        List<CheckedLine> discarded = withStatus(lines, false);
        List<Outcome> outcomes = new ArrayList<>();
        if (!valid.isEmpty()) {
            outcomes.add(new Outcome(OutcomeType.ORDINE, OutcomeStatus.VALIDATA,
                    toJson(request, valid, address), List.of(), warnings(valid)));
        }
        if (!discarded.isEmpty()) {
            outcomes.add(rejected(request, discarded, address, List.of()));
        }
        return outcomes;
    }

    private static Outcome rejected(RequestData request, List<CheckedLine> lines, String address,
            List<OutcomeError> orderErrors) {
        List<OutcomeError> errors = new ArrayList<>(orderErrors);
        lines.forEach(line -> errors.addAll(line.errors()));
        boolean useful = lines.stream().anyMatch(line -> line.status() != Status.UNRECOVERABLE);
        return new Outcome(OutcomeType.ORDINE,
                useful ? OutcomeStatus.DA_VERIFICARE : OutcomeStatus.NON_RIUSCITA,
                useful ? toJson(request, lines, address) : null,
                List.copyOf(errors), warnings(lines));
    }

    private List<CheckedLine> checkLines(String text, ExtractedOrder order) {
        List<ExtractedLine> lines = Objects.requireNonNullElse(order.lines(), List.<ExtractedLine>of())
                .stream().map(line -> line == null ? EMPTY_LINE : line).toList();
        QuantityFinder.Message message = quantities.read(text,
                lines.stream().map(OrderValidator::itemCodeText).filter(Objects::nonNull).toList());
        Set<Integer> usedCodes = new HashSet<>();
        List<CheckedLine> result = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            result.add(checkLine(text, message, i + 1, lines.get(i), usedCodes));
        }
        return result;
    }

    /** @param usedCodes posizioni dei codici già usate da una riga valida */
    private CheckedLine checkLine(String text, QuantityFinder.Message message, int number,
            ExtractedLine line, Set<Integer> usedCodes) {
        List<OutcomeError> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        // Senza una frase d'origine la riga non è valida, ma nel resto del testo può esserci
        // abbastanza per farla completare a una persona
        boolean sourceFound = TextSearch.contains(text, line.sourceText());
        String evidence = sourceFound ? line.sourceText() : text;
        if (!sourceFound) {
            errors.add(error("testoOrigine", number, ErrorCode.TESTO_ORIGINE_NON_TROVATO,
                    "Frase d'origine non presente nel testo", line.sourceText()));
        }

        Reading<String> codeInText = itemCodes.read(itemCodeText(line), evidence, text);
        Reading<String> itemCode =
                codeInText.confirm(line.itemCode(), ErrorCode.CODICE_DISCORDANTE);
        if (!itemCode.isValid()) {
            errors.add(error("codiceArticolo", number, itemCode.error(),
                    "Codice articolo assente o non affidabile", itemCodeText(line)));
        }

        QuantityFinder.Result found = message.find(new QuantityFinder.Line(
                sourceFound ? line.sourceText() : null, codeInText.value(), line.unitOfMeasure(),
                line.description()));
        Reading<Integer> quantity =
                found.reading().confirm(line.quantity(), ErrorCode.QUANTITA_DISCORDANTE);
        String quantityMessage = found.doubt() == null
                ? "Quantità assente o non affidabile"
                : "Quantità non affidabile per la presenza di \"" + found.doubt() + "\"";
        if (errors.isEmpty() && quantity.isValid()
                && found.codes().stream().filter(usedCodes::add).findFirst().isEmpty()) {
            quantity = new Reading<>(null, ErrorCode.QUANTITA_AMBIGUA);
            quantityMessage = "La stessa parte del testo è già usata da un'altra riga";
        }
        if (!quantity.isValid()) {
            errors.add(error("quantita", number, quantity.error(), quantityMessage,
                    Objects.toString(line.quantity(), null)));
        }

        String unit = ValidationService.isBlank(line.unitOfMeasure()) ? null : line.unitOfMeasure();
        if (unit != null && !(quantity.isValid()
                ? found.unitNearby() : TextSearch.contains(evidence, unit))) {
            warnings.add("Riga " + number + ": unità di misura \"" + unit
                    + "\" ignorata, non è accanto alla quantità");
            unit = null;
        }

        Status status = errors.isEmpty() ? Status.VALID
                : itemCode.error() == ErrorCode.CODICE_ASSENTE
                        && quantity.error() == ErrorCode.QUANTITA_ASSENTE ? Status.UNRECOVERABLE
                : Status.TO_VERIFY;
        return new CheckedLine(number, status, itemCode.value(), quantity.value(), unit,
                sourceFound ? line.sourceText() : null,
                ValidationService.isBlank(line.description()) ? null : line.description(),
                List.copyOf(errors), List.copyOf(warnings));
    }

    /** Se l'LLM non riporta il frammento, il codice può comunque comparire così com'è. */
    private static String itemCodeText(ExtractedLine line) {
        return ValidationService.isBlank(line.itemCodeText())
                ? line.itemCode() : line.itemCodeText();
    }

    private boolean isKnownAddress(String address, String text) {
        return addressPlaceholder.matcher(address).matches()
                && Placeholders.allExist(address, text);
    }

    private static List<CheckedLine> withStatus(List<CheckedLine> lines, boolean valid) {
        return lines.stream().filter(line -> (line.status() == Status.VALID) == valid).toList();
    }

    private static List<String> warnings(List<CheckedLine> lines) {
        return lines.stream().flatMap(line -> line.warnings().stream()).toList();
    }

    private static OutcomeError error(String field, int number, ErrorCode code, String message,
            String readValue) {
        return new OutcomeError("righe." + field, number, code, message, readValue);
    }

    private static ObjectNode toJson(RequestData request, List<CheckedLine> lines, String address) {
        ObjectNode json = JsonNodeFactory.instance.objectNode()
                .put("idRichiesta", request.requestId())
                .put("tipo", OutcomeType.ORDINE.name())
                .put("cliente", request.customerId());
        ArrayNode rows = json.putArray("righe");
        for (CheckedLine line : lines) {
            rows.addObject()
                    .put("codiceArticolo", line.itemCode())
                    .put("quantita", line.quantity())
                    .put("unitaMisura", line.unitOfMeasure())
                    .put("testoOrigine", line.sourceText())
                    .put("descrizione", line.description());
        }
        json.putObject("spedizione").put("indirizzo", address);
        return json;
    }
}
