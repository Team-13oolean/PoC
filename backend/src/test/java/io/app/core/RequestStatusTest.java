package io.app.core;

import static io.app.core.RequestStatus.NEEDS_REVIEW;
import static io.app.core.RequestStatus.EXTRACTED;
import static io.app.core.RequestStatus.FORWARDED;
import static io.app.core.RequestStatus.FORWARDING_FAILED;
import static io.app.core.RequestStatus.INTERPRETED;
import static io.app.core.RequestStatus.FAILED;
import static io.app.core.RequestStatus.RECEIVED;
import static io.app.core.RequestStatus.VALIDATED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class RequestStatusTest {

    @Test
    void followsTheNormalPath() {
        assertThat(RECEIVED.canMoveTo(EXTRACTED)).isTrue();
        assertThat(EXTRACTED.canMoveTo(INTERPRETED)).isTrue();
        assertThat(INTERPRETED.canMoveTo(VALIDATED)).isTrue();
        assertThat(VALIDATED.canMoveTo(FORWARDED)).isTrue();
    }

    @Test
    void rejectsSkippedAndRepeatedSteps() {
        assertThat(RECEIVED.canMoveTo(FORWARDED)).isFalse();
        assertThat(EXTRACTED.canMoveTo(VALIDATED)).isFalse();
        assertThat(EXTRACTED.canMoveTo(EXTRACTED)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(names = {"RECEIVED", "EXTRACTED", "INTERPRETED"})
    void processingErrorsEndInFailed(RequestStatus status) {
        assertThat(status.canMoveTo(FAILED)).isTrue();
    }

    @Test
    void validationCanAskForAPerson() {
        assertThat(INTERPRETED.canMoveTo(NEEDS_REVIEW)).isTrue();
        assertThat(NEEDS_REVIEW.canMoveTo(FORWARDED)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(names = {"INTERPRETED", "VALIDATED", "NEEDS_REVIEW"})
    void canBeProcessedAgain(RequestStatus status) {
        assertThat(status.canMoveTo(INTERPRETED)).isTrue();
    }

    @ParameterizedTest
    @EnumSource(names = {"FORWARDED", "FORWARDING_FAILED", "FAILED"})
    void cannotBeProcessedAgain(RequestStatus status) {
        assertThat(status.canMoveTo(INTERPRETED)).isFalse();
    }

    @Test
    void forwardingCanBeRetried() {
        assertThat(VALIDATED.canMoveTo(FORWARDING_FAILED)).isTrue();
        assertThat(FORWARDING_FAILED.canMoveTo(FORWARDING_FAILED)).isTrue();
        assertThat(FORWARDING_FAILED.canMoveTo(VALIDATED)).isTrue();
        assertThat(FORWARDING_FAILED.canMoveTo(FORWARDED)).isFalse();
        assertThat(FORWARDING_FAILED.isFinal()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(names = {"FORWARDED", "FAILED"})
    void finalStatesHaveNoWayOut(RequestStatus status) {
        assertThat(status.isFinal()).isTrue();
    }

    @Test
    void oneValidOutcomeIsEnoughToValidate() {
        assertThat(summary(OutcomeStatus.NEEDS_REVIEW, OutcomeStatus.VALIDATED)).isEqualTo(VALIDATED);
    }

    @Test
    void withoutValidOutcomesAPersonIsAskedBeforeGivingUp() {
        assertThat(summary(OutcomeStatus.FAILED, OutcomeStatus.NEEDS_REVIEW))
                .isEqualTo(NEEDS_REVIEW);
        assertThat(summary(OutcomeStatus.FAILED)).isEqualTo(FAILED);
    }

    @Test
    void summarizesTheForwardingOfSeveralOutcomes() {
        assertThat(summary(OutcomeStatus.FORWARDED, OutcomeStatus.VALIDATED)).isEqualTo(VALIDATED);
        assertThat(summary(OutcomeStatus.VALIDATED, OutcomeStatus.FORWARDING_FAILED))
                .isEqualTo(FORWARDING_FAILED);
        assertThat(summary(OutcomeStatus.FORWARDED, OutcomeStatus.NEEDS_REVIEW))
                .isEqualTo(FORWARDED);
    }

    @Test
    void cannotSummarizeWithoutOutcomes() {
        assertThatThrownBy(() -> RequestStatus.fromOutcomes(List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static RequestStatus summary(OutcomeStatus... outcomes) {
        return RequestStatus.fromOutcomes(List.of(outcomes));
    }
}
