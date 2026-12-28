package io.app;

import static org.assertj.core.api.Assertions.assertThat;

import io.app.interpretation.InterpretationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Verifica che il contesto Spring si avvii correttamente:
 * fallisce se la configurazione o il cablaggio dei componenti sono errati.
 */
@SpringBootTest
class PocApplicationTests {

    @Test
    void contextLoads() {
    }

    /** Il modello reale è collegato, ma all'avvio non viene chiamato. */
    @Test
    void interpretationIsWired(@Autowired InterpretationService service) {
        assertThat(service).isNotNull();
    }
}
