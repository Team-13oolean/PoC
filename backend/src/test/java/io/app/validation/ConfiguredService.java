package io.app.validation;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;

import io.app.shared.OutcomeStatus;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

/** Validazione con le regole di {@code application.yml}: i test provano la configurazione vera. */
public final class ConfiguredService {

    private ConfiguredService() {
    }

    static ValidationService create() {
        return new ValidationService(properties(), new OutcomeSchemas());
    }

    static ValidationService create(OutcomeStatus otherOutcome) {
        return new ValidationService(
                properties(Map.of("app.validation.other-outcome", otherOutcome.name())),
                new OutcomeSchemas());
    }

    public static ValidationProperties properties() {
        return properties(Map.of());
    }

    private static ValidationProperties properties(Map<String, Object> overrides) {
        try {
            var environment = new StandardEnvironment();
            new YamlPropertySourceLoader().load("yml", new ClassPathResource("application.yml"))
                    .forEach(environment.getPropertySources()::addLast);
            environment.getPropertySources().addFirst(new MapPropertySource("test", overrides));
            return Binder.get(environment).bind("app.validation", ValidationProperties.class).get();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
