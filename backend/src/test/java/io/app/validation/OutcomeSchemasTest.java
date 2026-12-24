package io.app.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.app.shared.ErrorCode;
import io.app.shared.OutcomeError;
import io.app.shared.OutcomeType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class OutcomeSchemasTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String ORDER = """
            {
              "idRichiesta": "REQ-001",
              "tipo": "ORDINE",
              "cliente": "CLI-001",
              "righe": [
                {
                  "codiceArticolo": "AB-123",
                  "quantita": 10,
                  "unitaMisura": "pezzi",
                  "testoOrigine": "mi servono 10 pezzi di AB-123",
                  "descrizione": null
                }
              ],
              "spedizione": { "indirizzo": "[INDIRIZZO_1]" }
            }
            """;
    private static final String TICKET = """
            {
              "idRichiesta": "REQ-002",
              "tipo": "ASSISTENZA",
              "cliente": "CLI-001",
              "oggetto": "Merce danneggiata",
              "descrizione": "5 pezzi dell'ordine 4567 arrivati rotti",
              "riferimentoOrdine": "4567",
              "codiceArticolo": null
            }
            """;

    private final OutcomeSchemas schemas = new OutcomeSchemas();
    private final ObjectNode order = parse(ORDER);
    private final ObjectNode line = (ObjectNode) order.at("/righe/0");
    private final ObjectNode ticket = parse(TICKET);

    @Test
    void acceptsTheExamplesFromTheRules() {
        assertThat(validateOrder()).isEmpty();
        assertThat(validateTicket()).isEmpty();
    }

    @Test
    void optionalFieldsCanBeNullOrMissing() {
        line.putNull("unitaMisura").remove("descrizione");
        ((ObjectNode) order.get("spedizione")).putNull("indirizzo");
        ticket.remove("codiceArticolo");

        assertThat(validateOrder()).isEmpty();
        assertThat(validateTicket()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"idRichiesta", "tipo", "cliente", "righe"})
    void orderFieldsAreRequired(String field) {
        assertRequired(OutcomeType.ORDINE, order, order, field, "/" + field);
    }

    @ParameterizedTest
    @ValueSource(strings = {"codiceArticolo", "quantita", "testoOrigine"})
    void lineFieldsAreRequired(String field) {
        assertRequired(OutcomeType.ORDINE, order, line, field, "/righe/0/" + field);
    }

    @ParameterizedTest
    @ValueSource(strings = {"idRichiesta", "tipo", "cliente", "oggetto", "descrizione",
        "riferimentoOrdine"})
    void ticketFieldsAreRequired(String field) {
        assertRequired(OutcomeType.ASSISTENZA, ticket, ticket, field, "/" + field);
    }

    @ParameterizedTest
    @ValueSource(strings = {"unitaMisura", "descrizione"})
    void optionalTextsCannotBeBlank(String field) {
        line.put(field, " ");

        assertThat(validateOrder()).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource({"0", "-1", "1.5", "'\"10\"'", "true"})
    void quantityMustBeAPositiveInteger(String value) throws JsonProcessingException {
        line.set("quantita", MAPPER.readTree(value));

        assertThat(validateOrder()).extracting(OutcomeError::field)
                .containsExactly("/righe/0/quantita");
    }

    @Test
    void anOrderNeedsAtLeastOneLine() {
        order.putArray("righe");

        assertThat(validateOrder()).extracting(OutcomeError::field).containsExactly("/righe");
    }

    @Test
    void internalFieldsCannotReachTheFinalJson() {
        line.put("codiceTesto", "ab 123");
        ticket.put("codiceTesto", "ab 123");

        assertThat(validateOrder()).hasSize(1);
        assertThat(validateTicket()).hasSize(1);
    }

    @Test
    void theTypeMustMatchTheSchema() {
        assertThat(schemas.validate(OutcomeType.ASSISTENZA, order)).isNotEmpty();
        assertThat(schemas.validate(OutcomeType.ORDINE, ticket)).isNotEmpty();
    }

    @Test
    void otherMessagesHaveNoSchema() {
        assertThatThrownBy(() -> schemas.validate(OutcomeType.ALTRO, order))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void messagesAreInItalian() {
        order.remove("cliente");

        assertThat(validateOrder().get(0).message()).isEqualTo("proprietà richiesta 'cliente' non trovata");
    }

    /** Un campo obbligatorio non può mancare, essere {@code null}, vuoto o di soli spazi. */
    private void assertRequired(OutcomeType type, JsonNode json, ObjectNode parent, String field,
            String path) {
        for (String value : new String[] {null, "", "  "}) {
            parent.put(field, value);
            assertInvalid(type, json, path);
        }
        parent.remove(field);
        assertInvalid(type, json, path);
    }

    private void assertInvalid(OutcomeType type, JsonNode json, String path) {
        assertThat(schemas.validate(type, json)).isNotEmpty().allSatisfy(error -> {
            assertThat(error.field()).isEqualTo(path);
            assertThat(error.code()).isEqualTo(ErrorCode.SCHEMA_NON_RISPETTATO);
        });
    }

    private List<OutcomeError> validateOrder() {
        return schemas.validate(OutcomeType.ORDINE, order);
    }

    private List<OutcomeError> validateTicket() {
        return schemas.validate(OutcomeType.ASSISTENZA, ticket);
    }

    private static ObjectNode parse(String json) {
        try {
            return (ObjectNode) MAPPER.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(e);
        }
    }
}
