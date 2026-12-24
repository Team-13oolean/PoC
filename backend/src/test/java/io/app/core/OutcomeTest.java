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
        assertThatThrownBy(() -> outcome(OutcomeType.ORDINE, OutcomeStatus.VALIDATED, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void otherMessagesHaveNoJson() {
        assertThatThrownBy(() -> outcome(OutcomeType.ALTRO, OutcomeStatus.NEEDS_REVIEW, "{}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatCode(() -> outcome(OutcomeType.ALTRO, OutcomeStatus.NEEDS_REVIEW, null))
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @EnumSource(names = {"FORWARDED", "FORWARDING_FAILED"})
    void validationCannotProduceForwardingStates(OutcomeStatus status) {
        assertThatThrownBy(() -> outcome(OutcomeType.ORDINE, status, "{}"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void onlyValidOutcomesAreForwarded() {
        assertThat(OutcomeStatus.VALIDATED.canBeForwarded()).isTrue();
        assertThat(OutcomeStatus.FORWARDING_FAILED.canBeForwarded()).isFalse();
        assertThat(OutcomeStatus.NEEDS_REVIEW.canBeForwarded()).isFalse();
        assertThat(OutcomeStatus.FAILED.canBeForwarded()).isFalse();
        assertThat(OutcomeStatus.FORWARDED.canBeForwarded()).isFalse();
    }

    @Test
    void retriesStopAtTheMaximum() {
        assertThat(saved(OutcomeStatus.FORWARDING_FAILED, 2).canBeRetried(3)).isTrue();
        assertThat(saved(OutcomeStatus.FORWARDING_FAILED, 3).canBeRetried(3)).isFalse();
        assertThat(saved(OutcomeStatus.VALIDATED, 0).canBeRetried(3)).isFalse();
        assertThat(saved(OutcomeStatus.NEEDS_REVIEW, 0).canBeRetried(3)).isFalse();
    }

    private static Outcome saved(OutcomeStatus status, int attempts) {
        return new Outcome(UUID.randomUUID(), OutcomeType.ORDINE, status, "{}", List.of(), List.of(),
                null, attempts);
    }

    private static NewOutcome outcome(OutcomeType type, OutcomeStatus status, String json) {
        return new NewOutcome(type, status, json, List.of(), List.of());
    }
}
