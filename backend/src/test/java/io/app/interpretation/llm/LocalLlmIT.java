package io.app.interpretation.llm;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.request.ResponseFormat;
import dev.langchain4j.model.chat.request.ResponseFormatType;
import dev.langchain4j.model.chat.request.json.JsonRawSchema;
import dev.langchain4j.model.chat.request.json.JsonSchema;
import io.app.interpretation.InterpretationService;
import io.app.shared.ExtractedLine;
import io.app.shared.Interpretation;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Prova con il modello reale indicato nella configurazione, che deve essere attivo. Si avvia a mano:
 * {@code ./mvnw test -Dtest=LocalLlmIT}
 */
@Tag("local-llm")
@SpringBootTest
class LocalLlmIT {

    @Autowired
    private LangChainLlmClient client;
    @Autowired
    private InterpretationService service;

    /** Si chiede apposta altro: solo un server che applica lo schema risponde con questo JSON. */
    @Test
    void serverEnforcesTheSchema() throws Exception {
        String schema = """
                {"type":"object","properties":{"colore":{"type":"string","enum":["viola-7"]}},
                "required":["colore"],"additionalProperties":false}""";

        String answer = client.send(ChatRequest.builder()
                .messages(UserMessage.from("Scrivi una frase sul mare. Non usare JSON."))
                .responseFormat(ResponseFormat.builder()
                        .type(ResponseFormatType.JSON)
                        .jsonSchema(JsonSchema.builder().name("prova")
                                .rootElement(JsonRawSchema.from(schema)).build())
                        .build())
                .build()).aiMessage().text();

        JsonNode json = new ObjectMapper().readTree(answer);
        assertThat(json.path("colore").asText()).isEqualTo("viola-7");
        assertThat(Set.copyOf(json.properties())).hasSize(1);
    }

    @Test
    void readsASimpleOrder() {
        Interpretation result = service.interpret("Buongiorno, mi servono 10 pezzi di AB-123");

        assertThat(result.ticket()).isNull();
        assertThat(result.order().lines()).singleElement()
                .extracting(ExtractedLine::itemCode, ExtractedLine::quantity)
                .containsExactly("AB-123", 10);
    }
}
