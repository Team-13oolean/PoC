package io.app.interpretation.llm;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.request.ResponseFormat;
import dev.langchain4j.model.chat.request.ResponseFormatType;
import dev.langchain4j.model.chat.request.json.JsonRawSchema;
import dev.langchain4j.model.chat.request.json.JsonSchema;
import io.app.interpretation.LlmException;

import org.springframework.core.io.ClassPathResource;

/**
 * Un compito affidato al modello: istruzioni, schema della risposta e lettura del risultato.
 *
 * <p>La risposta si controlla con lo stesso schema inviato al modello, perché un server compatibile
 * con OpenAI può ignorarlo senza dare errore. Una risposta con altri campi sembrerebbe altrimenti un
 * messaggio senza dati.
 */
final class LlmTask<T> {

    private static final ObjectMapper MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();
    private static final SchemaRegistry SCHEMAS =
            SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);

    private final SystemMessage instructions;
    private final ResponseFormat responseFormat;
    private final Schema schema;
    private final Class<T> resultType;

    /**
     * @param name           nome del file delle istruzioni e di quello dello schema
     * @param itemCodeFormat formato dei codici articolo, spiegato a parole
     */
    LlmTask(String name, Class<T> resultType, String itemCodeFormat) {
        String schemaText = read("schemas/llm/" + name + ".schema.json");
        this.instructions = SystemMessage.from(read("prompts/" + name + ".txt")
                .replace("{{regole_comuni}}", read("prompts/comune.txt").strip())
                .replace("{{formato_codici}}", itemCodeFormat));
        this.responseFormat = ResponseFormat.builder()
                .type(ResponseFormatType.JSON)
                .jsonSchema(JsonSchema.builder()
                        .name(name)
                        .rootElement(JsonRawSchema.from(schemaText))
                        .build())
                .build();
        this.schema = SCHEMAS.getSchema(schemaText, InputFormat.JSON);
        this.resultType = resultType;
    }

    /** Il testo del cliente è delimitato e separato dalle istruzioni, ma non viene modificato. */
    ChatRequest request(String text) {
        return ChatRequest.builder()
                .messages(instructions,
                        UserMessage.from("<messaggio>\n" + text + "\n</messaggio>"))
                .responseFormat(responseFormat)
                .build();
    }

    /**
     * @throws LlmException se la risposta non è il JSON richiesto. Il messaggio non riporta la
     *                      risposta, che può contenere parti del testo del cliente
     */
    T parse(String response) {
        try {
            JsonNode json = MAPPER.readTree(response);
            List<Error> errors = schema.validate(json);
            if (!errors.isEmpty()) {
                Error first = errors.getFirst();
                throw new LlmException("risposta diversa dallo schema: regola \"%s\" in \"%s\""
                        .formatted(first.getKeyword(), first.getInstanceLocation()));
            }
            return MAPPER.treeToValue(json, resultType);
        } catch (JsonProcessingException e) {
            throw new LlmException("risposta non leggibile come JSON");
        }
    }

    private static String read(String path) {
        try {
            return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("File non leggibile: " + path, e);
        }
    }
}
