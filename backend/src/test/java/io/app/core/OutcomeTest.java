package io.app.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class OutcomeTest {

    @Test
    void aValidOutcomeNeedsTheJson() {
        assertThatThrownBy(() -> outcome(OutcomeType.ORDINE, OutcomeStatus.VALIDATA, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void otherMessagesHaveNoJson() {
        assertThatThrownBy(() -> outcome(OutcomeType.ALTRO, OutcomeStatus.DA_VERIFICARE, "{}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatCode(() -> outcome(OutcomeType.ALTRO, OutcomeStatus.DA_VERIFICARE, null))
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @EnumSource(names = {"INOLTRATA", "INOLTRO_FALLITO"})
    void validationCannotProduceForwardingStates(OutcomeStatus status) {
        assertThatThrownBy(() -> outcome(OutcomeType.ORDINE, status, "{}"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void onlyValidOutcomesAreForwarded() {
        assertThat(OutcomeStatus.VALIDATA.canBeForwarded()).isTrue();
        assertThat(OutcomeStatus.INOLTRO_FALLITO.canBeForwarded()).isFalse();
        assertThat(OutcomeStatus.DA_VERIFICARE.canBeForwarded()).isFalse();
        assertThat(OutcomeStatus.NON_RIUSCITA.canBeForwarded()).isFalse();
        assertThat(OutcomeStatus.INOLTRATA.canBeForwarded()).isFalse();
    }

    @Test
    void retriesStopAtTheMaximum() {
        assertThat(saved(OutcomeStatus.INOLTRO_FALLITO, 2).canBeRetried(3)).isTrue();
        assertThat(saved(OutcomeStatus.INOLTRO_FALLITO, 3).canBeRetried(3)).isFalse();
        assertThat(saved(OutcomeStatus.VALIDATA, 0).canBeRetried(3)).isFalse();
        assertThat(saved(OutcomeStatus.DA_VERIFICARE, 0).canBeRetried(3)).isFalse();
    }

    private static Outcome saved(OutcomeStatus status, int attempts) {
        return new Outcome(UUID.randomUUID(), OutcomeType.ORDINE, status, "{}", List.of(), List.of(),
                null, attempts);
    }

    private static NewOutcome outcome(OutcomeType type, OutcomeStatus status, String json) {
        return new NewOutcome(type, status, json, List.of(), List.of());
    }
}
