package io.app.validation;

import static org.assertj.core.api.Assertions.assertThat;

import io.app.shared.OutcomeStatus;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Verifica che {@code application.yml} contenga regole di validazione valide. */
class ValidationPropertiesTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(ValidationConfig.class);

    @Test
    void readsApplicationYml() {
        context.run(app -> {
            ValidationProperties validation = app.getBean(ValidationProperties.class);

            assertThat(validation.otherOutcome()).isEqualTo(OutcomeStatus.NEEDS_REVIEW);
            assertThat(validation.knownUnits()).contains("pz", "scatole");
        });
    }

    @Test
    void itemCodeFormatAndOutputWorkTogether() {
        context.run(app -> {
            var itemCode = app.getBean(ValidationProperties.class).itemCode();

            assertThat(itemCode.format().matcher("AB123").replaceAll(itemCode.output()))
                    .isEqualTo("AB-123");
        });
    }

    @Test
    void otherMessagesCanNeverBeValidated() {
        context.withPropertyValues("app.validation.other-outcome=VALIDATED")
                .run(app -> assertThat(app).getFailure()
                        .hasStackTraceContaining("other-outcome non può essere VALIDATED"));
    }
}
