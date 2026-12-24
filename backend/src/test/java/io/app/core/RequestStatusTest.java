package io.app.core;

import static io.app.core.RequestStatus.DA_VERIFICARE;
import static io.app.core.RequestStatus.ESTRATTA;
import static io.app.core.RequestStatus.INOLTRATA;
import static io.app.core.RequestStatus.INOLTRO_FALLITO;
import static io.app.core.RequestStatus.INTERPRETATA;
import static io.app.core.RequestStatus.NON_RIUSCITA;
import static io.app.core.RequestStatus.RICEVUTA;
import static io.app.core.RequestStatus.VALIDATA;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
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
    void validationCanAskForAPerson() {
        assertThat(INTERPRETATA.canMoveTo(DA_VERIFICARE)).isTrue();
        assertThat(DA_VERIFICARE.canMoveTo(INOLTRATA)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(names = {"INTERPRETATA", "VALIDATA", "DA_VERIFICARE"})
    void canBeProcessedAgain(RequestStatus status) {
        assertThat(status.canMoveTo(INTERPRETATA)).isTrue();
    }

    @ParameterizedTest
    @EnumSource(names = {"INOLTRATA", "INOLTRO_FALLITO", "NON_RIUSCITA"})
    void cannotBeProcessedAgain(RequestStatus status) {
        assertThat(status.canMoveTo(INTERPRETATA)).isFalse();
    }

    @Test
    void forwardingCanBeRetried() {
        assertThat(VALIDATA.canMoveTo(INOLTRO_FALLITO)).isTrue();
        assertThat(INOLTRO_FALLITO.canMoveTo(INOLTRO_FALLITO)).isTrue();
        assertThat(INOLTRO_FALLITO.canMoveTo(VALIDATA)).isTrue();
        assertThat(INOLTRO_FALLITO.canMoveTo(INOLTRATA)).isFalse();
        assertThat(INOLTRO_FALLITO.isFinal()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(names = {"INOLTRATA", "NON_RIUSCITA"})
    void finalStatesHaveNoWayOut(RequestStatus status) {
        assertThat(status.isFinal()).isTrue();
    }

    @Test
    void oneValidOutcomeIsEnoughToValidate() {
        assertThat(summary(OutcomeStatus.DA_VERIFICARE, OutcomeStatus.VALIDATA)).isEqualTo(VALIDATA);
    }

    @Test
    void withoutValidOutcomesAPersonIsAskedBeforeGivingUp() {
        assertThat(summary(OutcomeStatus.NON_RIUSCITA, OutcomeStatus.DA_VERIFICARE))
                .isEqualTo(DA_VERIFICARE);
        assertThat(summary(OutcomeStatus.NON_RIUSCITA)).isEqualTo(NON_RIUSCITA);
    }

    @Test
    void summarizesTheForwardingOfSeveralOutcomes() {
        assertThat(summary(OutcomeStatus.INOLTRATA, OutcomeStatus.VALIDATA)).isEqualTo(VALIDATA);
        assertThat(summary(OutcomeStatus.VALIDATA, OutcomeStatus.INOLTRO_FALLITO))
                .isEqualTo(INOLTRO_FALLITO);
        assertThat(summary(OutcomeStatus.INOLTRATA, OutcomeStatus.DA_VERIFICARE))
                .isEqualTo(INOLTRATA);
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
