package io.app.interpretation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Verifica che {@code application.yml} contenga una configurazione valida per il modello. */
class AiPropertiesTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(InterpretationConfig.class);

    @Test
    void readsApplicationYml() {
        context.run(app -> {
            AiProperties ai = app.getBean(AiProperties.class);

            assertThat(ai.baseUrl()).isNotBlank();
            assertThat(ai.modelName()).isNotBlank();
            assertThat(ai.temperature()).isZero();
            assertThat(ai.timeout()).isEqualTo(Duration.ofSeconds(120));
            assertThat(ai.maxAttempts()).isEqualTo(3);
            assertThat(ai.maxConcurrentCalls()).isEqualTo(1);
            assertThat(ai.itemCodeFormat()).isNotBlank();
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"max-attempts=0", "max-concurrent-calls=0", "item-code-format="})
    void rejectsInvalidValues(String property) {
        context.withPropertyValues("app.ai." + property)
                .run(app -> assertThat(app).hasFailed());
    }
}
