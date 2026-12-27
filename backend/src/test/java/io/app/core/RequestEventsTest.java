package io.app.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.Async;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Verifica che un modulo agganciato come in {@code package-info} parta da solo. Avvia il server web
 * vero, come l'applicazione: quello simulato non segnala alcuni errori di configurazione.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RequestEventsTest {

    @Autowired
    private RequestService requests;

    @Autowired
    private FakeExtraction extraction;

    @Test
    void aModuleStartsWhenTheEventArrives() {
        UUID id = requests.register(new NewRequest(Channel.EMAIL, "events-test", "a@example.com", null,
                Instant.now(), "Ordine", List.of())).orElseThrow();

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertThat(requests.find(id).status()).isEqualTo(RequestStatus.EXTRACTED));
        assertThat(extraction.thread()).isNotNull().isNotSameAs(Thread.currentThread());
    }

    @TestConfiguration
    static class Config {

        @Bean
        FakeExtraction fakeExtraction(RequestService requests) {
            return new FakeExtraction(requests);
        }
    }

    static class FakeExtraction {

        private final RequestService requests;
        private volatile Thread thread;

        FakeExtraction(RequestService requests) {
            this.requests = requests;
        }

        /** Un metodo e non il campo: con @Async il bean iniettato è un proxy. */
        Thread thread() {
            return thread;
        }

        @Async
        @TransactionalEventListener
        void on(RequestReceived event) {
            thread = Thread.currentThread();
            requests.markExtracted(event.requestId(), "testo");
        }
    }
}
