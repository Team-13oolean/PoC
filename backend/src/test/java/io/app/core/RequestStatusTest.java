package io.app.core;

import static io.app.core.RequestStatus.EXTRACTED;
import static io.app.core.RequestStatus.FAILED;
import static io.app.core.RequestStatus.FORWARDED;
import static io.app.core.RequestStatus.FORWARDING_FAILED;
import static io.app.core.RequestStatus.INTERPRETED;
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
    void forwardingCanBeRetried() {
        assertThat(VALIDATED.canMoveTo(FORWARDING_FAILED)).isTrue();
        assertThat(FORWARDING_FAILED.canMoveTo(FORWARDING_FAILED)).isTrue();
        assertThat(FORWARDING_FAILED.canMoveTo(FORWARDED)).isTrue();
        assertThat(FORWARDING_FAILED.isFinal()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(names = {"FORWARDED", "FAILED"})
    void finalStatesHaveNoWayOut(RequestStatus status) {
        assertThat(status.isFinal()).isTrue();
    }
}
