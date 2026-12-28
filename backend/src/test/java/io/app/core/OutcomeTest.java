package io.app.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class OutcomeTest {

    @Test
    void otherMessagesHaveNoJson() {
        assertThatThrownBy(() -> new Outcome(OutcomeType.OTHER, "{}", List.of(), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new Outcome(OutcomeType.OTHER, null, List.of(), List.of()).json()).isNull();
    }

    @Test
    void theTypeIsRequired() {
        assertThatThrownBy(() -> new Outcome(null, "{}", List.of(), List.of()))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void laterChangesToTheListsDoNotReachTheOutcome() {
        List<String> warnings = new ArrayList<>(List.of("Assistenza non elaborata"));
        Outcome outcome = new Outcome(OutcomeType.ORDER, "{}", List.of(), warnings);
        warnings.clear();

        assertThat(outcome.warnings()).containsExactly("Assistenza non elaborata");
    }
}
