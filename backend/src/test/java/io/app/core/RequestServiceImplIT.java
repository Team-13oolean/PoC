package io.app.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Regole e salvataggio su un PostgreSQL vero. Avvia solo il core, così i moduli veri non reagiscono
 * agli eventi dei test.
 */
@SpringBootTest(
        classes = {RequestServiceImpl.class, RequestRepository.class, AttachmentStorage.class,
            RequestServiceImplIT.Config.class},
        webEnvironment = SpringBootTest.WebEnvironment.NONE)
class RequestServiceImplIT {

    private static final int MAX_ATTEMPTS = 3;
    private static final Outcome ORDER =
            new Outcome(OutcomeType.ORDER, "{}", List.of(), List.of());

    @TempDir
    private static Path dir;

    @Autowired
    private RequestService service;

    @SpyBean
    private AttachmentStorage attachmentStorage;

    @Autowired
    private DeliveredEvents delivered;

    @Autowired
    private JdbcClient jdbc;

    private List<Object> events;

    @DynamicPropertySource
    static void useTemporaryFolder(DynamicPropertyRegistry registry) {
        registry.add("app.core.cartella-allegati", dir::toString);
    }

    @BeforeEach
    void startFromEmptyTables() {
        jdbc.sql("TRUNCATE requests CASCADE").update();
        events = delivered.events;
        events.clear();
    }

    @Test
    void registersARequestAndPublishesTheEvent() {
        UUID id = service.register(message(Channel.EMAIL, "msg-1")).orElseThrow();

        Request request = service.find(id);
        assertThat(request.status()).isEqualTo(RequestStatus.RECEIVED);
        assertThat(request.customerId()).isEqualTo("CLI-001");
        assertThat(request.outcome()).isNull();
        assertThat(events).containsExactly(new RequestReceived(id));
    }

    @Test
    void discardsAMessageAlreadyRegisteredOnTheSameChannel() {
        service.register(message(Channel.EMAIL, "msg-1"));

        assertThat(service.register(message(Channel.EMAIL, "msg-1"))).isEmpty();
        assertThat(service.register(message(Channel.WHATSAPP, "msg-1"))).isPresent();
        assertThat(service.findAll()).hasSize(2);
        assertThat(events).hasSize(2);
    }

    @Test
    void registersOnceEvenWhenTheSameMessageArrivesTogether() throws Exception {
        List<Callable<Optional<UUID>>> calls =
                Collections.nCopies(50, () -> service.register(message(Channel.EMAIL, "msg-1")));
        int registered = 0;
        try (ExecutorService executor = Executors.newFixedThreadPool(8)) {
            for (Future<Optional<UUID>> result : executor.invokeAll(calls)) {
                registered += result.get().isPresent() ? 1 : 0;
            }
        }

        assertThat(registered).isEqualTo(1);
        assertThat(events).hasSize(1);
    }

    @Test
    void savesAttachmentsInsideTheConfiguredFolder() throws IOException {
        UUID id = service.register(message(Channel.EMAIL, "msg-1",
                attachment("ordine.pdf", "uno"),
                attachment("../../fuori.pdf", "due"),
                attachment(null, "tre"))).orElseThrow();

        List<Attachment> saved = service.find(id).attachments();
        assertThat(saved).extracting(Attachment::fileName)
                .containsExactly("ordine.pdf", "../../fuori.pdf", null);
        assertThat(saved).extracting(Attachment::path).containsExactly(
                dir.resolve(id + "/1.pdf"), dir.resolve(id + "/2.pdf"), dir.resolve(id + "/3"));
        assertThat(Files.readString(saved.get(1).path())).isEqualTo("due");
    }

    @Test
    void aMessageWhoseAttachmentsCannotBeSavedCanBeRegisteredAgain() {
        doThrow(new UncheckedIOException(new IOException("disco pieno"))).doCallRealMethod()
                .when(attachmentStorage).save(any(), any());
        NewRequest message = message(Channel.EMAIL, "msg-1", attachment("ordine.pdf", "uno"));

        assertThatThrownBy(() -> service.register(message)).isInstanceOf(UncheckedIOException.class);
        assertThat(service.findAll()).isEmpty();
        assertThat(events).isEmpty();

        assertThat(service.register(message)).isPresent();
    }

    @Test
    void followsTheNormalPath() {
        UUID id = interpreted();
        service.markValidated(id, ORDER);
        service.markForwarded(id);

        Request request = service.find(id);
        assertThat(request.status()).isEqualTo(RequestStatus.FORWARDED);
        assertThat(request.extractedText()).isEqualTo("testo");
        assertThat(request.interpretationJson()).isEqualTo("{}");
        assertThat(request.outcome()).isEqualTo(ORDER);
        assertThat(request.forwardingAttempts()).isEqualTo(1);
        assertThat(events).containsExactly(new RequestReceived(id), new RequestExtracted(id),
                new RequestInterpreted(id), new RequestValidated(id));
        assertThat(service.history(id)).extracting(RequestLogEntry::from).containsExactly(
                null, RequestStatus.RECEIVED, RequestStatus.EXTRACTED, RequestStatus.INTERPRETED,
                RequestStatus.VALIDATED);
        assertThat(service.history(id)).extracting(RequestLogEntry::to).containsExactly(
                RequestStatus.RECEIVED, RequestStatus.EXTRACTED, RequestStatus.INTERPRETED,
                RequestStatus.VALIDATED, RequestStatus.FORWARDED);
    }

    @Test
    void readsBackEverythingThatWasSaved() {
        UUID id = service.register(message(Channel.EMAIL, "msg-1")).orElseThrow();
        String json = "{\"tipo\":\"ORDINE\",  \"a\":1.0}";
        service.markExtracted(id, "prima\0 dopo");
        service.markInterpreted(id, json);
        Outcome doubtful = new Outcome(OutcomeType.SUPPORT, json,
                List.of(new OutcomeError("quantita", 2, "MANCANTE", "Manca la quantità", null)),
                List.of("L'unità di misura non è indicata"));
        service.markNeedsReview(id, doubtful);

        Request request = service.find(id);
        assertThat(request.sender()).isEqualTo("ordini@cliente-c001.example.com");
        assertThat(request.receivedAt()).isEqualTo(Instant.parse("2026-12-24T10:00:00Z"));
        assertThat(request.content()).isEqualTo("In allegato l'ordine");
        assertThat(request.extractedText()).isEqualTo("prima dopo");
        assertThat(request.interpretationJson()).isEqualTo(json);
        assertThat(request.outcome()).isEqualTo(doubtful);
    }

    @Test
    void requestsSurviveARestart() {
        UUID id = validated();

        try (ConfigurableApplicationContext restarted = new SpringApplicationBuilder(
                RequestServiceImpl.class, RequestRepository.class, AttachmentStorage.class,
                Config.class).web(WebApplicationType.NONE).run()) {
            RequestService afterRestart = restarted.getBean(RequestService.class);
            assertThat(afterRestart.find(id)).isEqualTo(service.find(id));
            assertThat(afterRestart.history(id)).hasSize(4);
        }
    }

    @Test
    void listsAllRequestsFromTheOldest() {
        UUID first = service.register(messageAt("2026-12-24T09:00:00Z")).orElseThrow();
        UUID third = service.register(messageAt("2026-12-24T11:00:00Z")).orElseThrow();
        UUID second = service.register(messageAt("2026-12-24T10:00:00Z")).orElseThrow();

        assertThat(service.findAll()).extracting(Request::id).containsExactly(first, second, third);
    }

    @Test
    void aRequestIsForwardedOnceEvenWhenTwoModulesTryTogether() throws Exception {
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            for (int round = 0; round < 20; round++) {
                UUID id = validated("msg-" + round);
                Callable<Boolean> forward = () -> {
                    try {
                        service.markForwarded(id);
                        return true;
                    } catch (InvalidTransitionException e) {
                        return false;
                    }
                };
                List<Boolean> accepted = new ArrayList<>();
                for (Future<Boolean> result : executor.invokeAll(List.of(forward, forward))) {
                    accepted.add(result.get());
                }

                assertThat(accepted).containsExactlyInAnyOrder(true, false);
                assertThat(service.find(id).forwardingAttempts()).isEqualTo(1);
            }
        }
    }

    @Test
    void aRejectedStepChangesNothing() {
        UUID id = service.register(message(Channel.EMAIL, "msg-1")).orElseThrow();
        Request before = service.find(id);
        events.clear();

        assertThatThrownBy(() -> service.markInterpreted(id, "{}"))
                .isInstanceOf(InvalidTransitionException.class);
        assertThatThrownBy(() -> service.markValidated(id, ORDER))
                .isInstanceOf(InvalidTransitionException.class);
        assertThat(service.find(id)).isEqualTo(before);
        assertThat(service.history(id)).hasSize(1);
        assertThat(events).isEmpty();
    }

    @Test
    void failureKeepsTheReasonAndStopsTheRequest() {
        UUID id = service.register(message(Channel.EMAIL, "msg-1")).orElseThrow();
        events.clear();
        service.markFailed(id, "PDF illeggibile");

        assertThat(service.find(id).status()).isEqualTo(RequestStatus.FAILED);
        assertThat(service.find(id).failureReason()).isEqualTo("PDF illeggibile");
        assertThat(service.history(id).getLast().detail()).isEqualTo("PDF illeggibile");
        assertThat(events).isEmpty();
        assertThatThrownBy(() -> service.markExtracted(id, "testo"))
                .isInstanceOf(InvalidTransitionException.class);
    }

    @Test
    void aRequestToReviewIsNotForwarded() {
        UUID id = interpreted();
        Outcome other = new Outcome(OutcomeType.OTHER, null, List.of(), List.of("Chiede i prezzi"));
        events.clear();
        service.markNeedsReview(id, other);

        assertThat(service.find(id).status()).isEqualTo(RequestStatus.NEEDS_REVIEW);
        assertThat(service.find(id).outcome()).isEqualTo(other);
        assertThat(events).isEmpty();
        assertThatThrownBy(() -> service.markForwarded(id))
                .isInstanceOf(InvalidTransitionException.class);
    }

    @Test
    void nothingIsValidatedWithoutTheJsonToForward() {
        UUID id = interpreted();

        assertThatThrownBy(() -> service.markValidated(
                id, new Outcome(OutcomeType.ORDER, null, List.of(), List.of())))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(service.find(id).status()).isEqualTo(RequestStatus.INTERPRETED);
    }

    @Test
    void aRepeatedValidationCannotReplaceTheOutcome() {
        UUID id = validated();
        Outcome repeated = new Outcome(OutcomeType.ORDER, "{\"nuovo\":true}", List.of(), List.of());

        assertThatThrownBy(() -> service.markValidated(id, repeated))
                .isInstanceOf(InvalidTransitionException.class);
        assertThat(service.find(id).outcome()).isEqualTo(ORDER);
    }

    @Test
    void aFailedForwardingIsRetried() {
        UUID id = validated();
        service.markForwardingFailed(id, "gestionale spento");
        assertThat(service.find(id).status()).isEqualTo(RequestStatus.FORWARDING_FAILED);
        assertThat(service.find(id).failureReason()).isEqualTo("gestionale spento");
        events.clear();

        assertThat(service.retryForwarding(id, MAX_ATTEMPTS)).isTrue();
        assertThat(service.find(id).status()).isEqualTo(RequestStatus.VALIDATED);
        assertThat(events).containsExactly(new RequestValidated(id));

        service.markForwarded(id);
        Request request = service.find(id);
        assertThat(request.status()).isEqualTo(RequestStatus.FORWARDED);
        assertThat(request.forwardingAttempts()).isEqualTo(2);
        // Il motivo dell'errore superato resta solo nello storico
        assertThat(request.failureReason()).isNull();
        assertThat(service.history(id)).extracting(RequestLogEntry::detail)
                .contains("gestionale spento");
    }

    @Test
    void retriesStopAtTheMaximum() {
        UUID id = validated();
        for (int attempt = 1; attempt < MAX_ATTEMPTS; attempt++) {
            service.markForwardingFailed(id, "gestionale spento");
            assertThat(service.retryForwarding(id, MAX_ATTEMPTS)).isTrue();
        }
        service.markForwardingFailed(id, null);
        events.clear();

        assertThat(service.retryForwarding(id, MAX_ATTEMPTS)).isFalse();
        assertThat(service.find(id).status()).isEqualTo(RequestStatus.FORWARDING_FAILED);
        assertThat(service.find(id).forwardingAttempts()).isEqualTo(MAX_ATTEMPTS);
        assertThat(events).isEmpty();
    }

    @Test
    void onlyAFailedForwardingIsRetried() {
        UUID id = validated();
        events.clear();

        assertThat(service.retryForwarding(id, MAX_ATTEMPTS)).isFalse();
        assertThat(service.find(id).status()).isEqualTo(RequestStatus.VALIDATED);
        assertThat(events).isEmpty();
    }

    @Test
    void aValidatedRequestIsNotInterpretedAgain() {
        UUID id = validated();

        assertThatThrownBy(() -> service.markInterpreted(id, "{\"nuovo\":true}"))
                .isInstanceOf(InvalidTransitionException.class);
        assertThat(service.find(id).interpretationJson()).isEqualTo("{}");
    }

    @Test
    void unknownIdsAreReported() {
        UUID unknown = UUID.randomUUID();

        assertThatThrownBy(() -> service.find(unknown))
                .isInstanceOf(RequestNotFoundException.class);
        assertThatThrownBy(() -> service.markExtracted(unknown, "testo"))
                .isInstanceOf(RequestNotFoundException.class);
        assertThatThrownBy(() -> service.history(unknown))
                .isInstanceOf(RequestNotFoundException.class);
    }

    private UUID interpreted() {
        return interpreted("msg-1");
    }

    private UUID interpreted(String externalMessageId) {
        UUID id = service.register(message(Channel.EMAIL, externalMessageId)).orElseThrow();
        service.markExtracted(id, "testo");
        service.markInterpreted(id, "{}");
        return id;
    }

    private UUID validated() {
        return validated("msg-1");
    }

    private UUID validated(String externalMessageId) {
        UUID id = interpreted(externalMessageId);
        service.markValidated(id, ORDER);
        return id;
    }

    private static NewRequest message(
            Channel channel, String externalMessageId, NewAttachment... attachments) {
        return new NewRequest(channel, externalMessageId, "ordini@cliente-c001.example.com", "CLI-001",
                Instant.parse("2026-12-24T10:00:00Z"), "In allegato l'ordine", List.of(attachments));
    }

    private static NewRequest messageAt(String receivedAt) {
        return new NewRequest(Channel.EMAIL, receivedAt, "ordini@cliente-c001.example.com", null,
                Instant.parse(receivedAt), "Ordine", List.of());
    }

    private static NewAttachment attachment(String fileName, String content) {
        return new NewAttachment(fileName, "application/pdf", content.getBytes());
    }

    @EnableAutoConfiguration
    static class Config {

        @Bean
        DeliveredEvents deliveredEvents() {
            return new DeliveredEvents();
        }
    }

    /** Raccoglie gli eventi come li riceve un modulo: solo a salvataggio concluso. */
    static class DeliveredEvents {

        private final List<Object> events = new CopyOnWriteArrayList<>();

        @TransactionalEventListener({RequestReceived.class, RequestExtracted.class,
            RequestInterpreted.class, RequestValidated.class})
        void on(Object event) {
            events.add(event);
        }
    }
}
