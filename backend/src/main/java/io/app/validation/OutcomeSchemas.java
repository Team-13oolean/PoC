package io.app.validation;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SchemaRegistryConfig;
import com.networknt.schema.SpecificationVersion;
import io.app.shared.ErrorCode;
import io.app.shared.OutcomeError;
import io.app.shared.OutcomeType;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * Ultimo controllo prima di {@code VALIDATA}: struttura, campi obbligatori e tipi del JSON finale.
 *
 * <p>Non si usa sugli esiti {@code DA_VERIFICARE}, dove i campi dubbi sono {@code null}.
 */
@Component
public class OutcomeSchemas {

    private final Map<OutcomeType, Schema> schemas;

    public OutcomeSchemas() {
        SchemaRegistryConfig italianMessages =
                SchemaRegistryConfig.builder().locale(Locale.ITALIAN).build();
        SchemaRegistry registry = SchemaRegistry.withDefaultDialect(
                SpecificationVersion.DRAFT_2020_12,
                builder -> builder.schemaRegistryConfig(italianMessages));
        this.schemas = Map.of(
                OutcomeType.ORDINE, load(registry, "ordine"),
                OutcomeType.ASSISTENZA, load(registry, "assistenza"));
    }

    /**
     * @return gli errori trovati, vuoto se il JSON rispetta lo schema
     * @throws IllegalArgumentException per {@code ALTRO}, che non produce un JSON
     */
    public List<OutcomeError> validate(OutcomeType type, JsonNode json) {
        Schema schema = schemas.get(type);
        if (schema == null) {
            throw new IllegalArgumentException("Nessuno schema per " + type);
        }
        return schema.validate(json).stream().map(OutcomeSchemas::toOutcomeError).toList();
    }

    private static OutcomeError toOutcomeError(Error error) {
        String field = error.getInstanceLocation().toString();
        if (error.getProperty() != null) {
            field += "/" + error.getProperty(); // campo mancante o non previsto
        }
        return new OutcomeError(field, null, ErrorCode.SCHEMA_NON_RISPETTATO, error.getMessage(), null);
    }

    private static Schema load(SchemaRegistry registry, String name) {
        var resource = new ClassPathResource("schemas/validation/" + name + ".schema.json");
        try (InputStream content = resource.getInputStream()) {
            return registry.getSchema(content, InputFormat.JSON);
        } catch (IOException e) {
            throw new UncheckedIOException("Schema non leggibile: " + resource.getPath(), e);
        }
    }
}
