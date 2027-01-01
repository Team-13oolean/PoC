package io.app.core;

import static io.app.core.RequestStatus.EXTRACTED;
import static io.app.core.RequestStatus.FAILED;
import static io.app.core.RequestStatus.FORWARDED;
import static io.app.core.RequestStatus.FORWARDING_FAILED;
import static io.app.core.RequestStatus.INTERPRETED;
import static io.app.core.RequestStatus.NEEDS_REVIEW;
import static io.app.core.RequestStatus.RECEIVED;
import static io.app.core.RequestStatus.VALIDATED;
import static org.assertj.core.api.Assertions.assertThat;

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
    void rejectsSkippedSteps() {
        assertThat(RECEIVED.canMoveTo(FORWARDED)).isFalse();
        assertThat(EXTRACTED.canMoveTo(VALIDATED)).isFalse();
        assertThat(INTERPRETED.canMoveTo(FORWARDED)).isFalse();
    }

    @ParameterizedTest
    @EnumSource
    void rejectsRepeatedSteps(RequestStatus status) {
        assertThat(status.canMoveTo(status)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(names = {"RECEIVED", "EXTRACTED", "INTERPRETED"})
    void processingErrorsEndInFailed(RequestStatus status) {
        assertThat(status.canMoveTo(FAILED)).isTrue();
    }

    @ParameterizedTest
    @EnumSource(names = {"RECEIVED", "EXTRACTED", "INTERPRETED"}, mode = EnumSource.Mode.EXCLUDE)
    void afterValidationARequestCannotFail(RequestStatus status) {
        assertThat(status.canMoveTo(FAILED)).isFalse();
    }

    @Test
    void validationCanAskForAPerson() {
        assertThat(INTERPRETED.canMoveTo(NEEDS_REVIEW)).isTrue();
    }

    @Test
    void forwardingIsRetriedThroughValidated() {
        assertThat(VALIDATED.canMoveTo(FORWARDING_FAILED)).isTrue();
        assertThat(FORWARDING_FAILED.canMoveTo(VALIDATED)).isTrue();
        assertThat(FORWARDING_FAILED.canMoveTo(FORWARDED)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(names = {"NEEDS_REVIEW", "FORWARDED", "FAILED"})
    void finalStatesHaveNoWayOut(RequestStatus status) {
        assertThat(status.isFinal()).isTrue();
    }
}
