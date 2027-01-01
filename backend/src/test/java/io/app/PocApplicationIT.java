package io.app;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Verifica che il contesto Spring si avvii correttamente:
 * fallisce se la configurazione, il cablaggio dei componenti o le migrazioni del database sono
 * errati. Avvia il server web vero: quello simulato non segnala alcuni errori di configurazione.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PocApplicationIT {

    @Test
    void contextLoads() {
    }
}
