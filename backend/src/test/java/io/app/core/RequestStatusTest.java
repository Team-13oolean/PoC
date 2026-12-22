package io.app.core;

import static io.app.core.RequestStatus.ESTRATTA;
import static io.app.core.RequestStatus.INOLTRATA;
import static io.app.core.RequestStatus.INOLTRO_FALLITO;
import static io.app.core.RequestStatus.INTERPRETATA;
import static io.app.core.RequestStatus.NON_RIUSCITA;
import static io.app.core.RequestStatus.RICEVUTA;
import static io.app.core.RequestStatus.VALIDATA;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class RequestStatusTest {

    @Test
    void followsTheNormalPath() {
        assertThat(RICEVUTA.canMoveTo(ESTRATTA)).isTrue();
        assertThat(ESTRATTA.canMoveTo(INTERPRETATA)).isTrue();
        assertThat(INTERPRETATA.canMoveTo(VALIDATA)).isTrue();
        assertThat(VALIDATA.canMoveTo(INOLTRATA)).isTrue();
    }

    @Test
    void rejectsSkippedAndRepeatedSteps() {
        assertThat(RICEVUTA.canMoveTo(INOLTRATA)).isFalse();
        assertThat(ESTRATTA.canMoveTo(VALIDATA)).isFalse();
        assertThat(ESTRATTA.canMoveTo(ESTRATTA)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(names = {"RICEVUTA", "ESTRATTA", "INTERPRETATA"})
    void processingErrorsEndInFailed(RequestStatus status) {
        assertThat(status.canMoveTo(NON_RIUSCITA)).isTrue();
    }

    @Test
    void forwardingCanBeRetried() {
        assertThat(VALIDATA.canMoveTo(INOLTRO_FALLITO)).isTrue();
        assertThat(INOLTRO_FALLITO.canMoveTo(INOLTRO_FALLITO)).isTrue();
        assertThat(INOLTRO_FALLITO.canMoveTo(INOLTRATA)).isTrue();
        assertThat(INOLTRO_FALLITO.isFinal()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(names = {"INOLTRATA", "NON_RIUSCITA"})
    void finalStatesHaveNoWayOut(RequestStatus status) {
        assertThat(status.isFinal()).isTrue();
    }
}
