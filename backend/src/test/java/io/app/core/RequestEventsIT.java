package io.app.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.Async;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Verifica che i moduli agganciati come in {@code package-info} partano da soli, uno dopo l'altro, e
 * trovino la richiesta già salvata. Avvia solo il core, così i moduli veri non reagiscono agli eventi del test.
 */
@SpringBootTest(
        classes = {RequestServiceImpl.class, RequestRepository.class, AttachmentStorage.class,
            CoreConfig.class, RequestEventsIT.Config.class},
        webEnvironment = SpringBootTest.WebEnvironment.NONE)
class RequestEventsIT {

    @Autowired
    private RequestService requests;

    @Autowired
    private FakeModules modules;

    @Test
    void modulesStartOneAfterTheOther() {
        UUID id = requests.register(new NewRequest(Channel.EMAIL, UUID.randomUUID().toString(),
                "a@example.com", null, Instant.now(), "Ordine", List.of())).orElseThrow();

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertThat(requests.find(id).status()).isEqualTo(RequestStatus.INTERPRETED));
        assertThat(modules.thread()).isNotNull().isNotSameAs(Thread.currentThread());
    }

    @EnableAutoConfiguration
    static class Config {

        @Bean
        FakeModules fakeModules(RequestService requests) {
            return new FakeModules(requests);
        }
    }

    /** Estrazione e Interpretazione finte. */
    static class FakeModules {

        private final RequestService requests;
        private volatile Thread thread;

        FakeModules(RequestService requests) {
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

        @Async
        @TransactionalEventListener
        void on(RequestExtracted event) {
            String text = requests.find(event.requestId()).extractedText();
            requests.markInterpreted(event.requestId(), "{\"letto\":\"" + text + "\"}");
        }
    }
}
