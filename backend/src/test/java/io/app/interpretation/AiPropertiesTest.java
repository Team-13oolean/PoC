package io.app.interpretation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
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
        });
    }

    @Test
    void rejectsZeroAttempts() {
        context.withPropertyValues("app.ai.max-attempts=0")
                .run(app -> assertThat(app).hasFailed());
    }
}
