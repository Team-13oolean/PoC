package io.app.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RequestServiceImplTest {

    private static final int MAX_ATTEMPTS = 3;

    @TempDir
    private Path dir;

    private final List<Object> events = Collections.synchronizedList(new ArrayList<>());
    private RequestServiceImpl service;

    @BeforeEach
    void createService() {
        service = new RequestServiceImpl(new AttachmentStorage(dir.toString()), events::add);
    }

    @Test
    void registersARequestAndPublishesTheEvent() {
        UUID id = service.register(message(Channel.EMAIL, "msg-1")).orElseThrow();

        Request request = service.find(id);
        assertThat(request.status()).isEqualTo(RequestStatus.RECEIVED);
        assertThat(request.customerId()).isEqualTo("CLI-001");
        assertThat(request.outcomes()).isEmpty();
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
    void aMessageWhoseAttachmentsCannotBeSavedCanBeRegisteredAgain() throws IOException {
        Path blocked = Files.createFile(dir.resolve("occupato"));
        service = new RequestServiceImpl(new AttachmentStorage(blocked.toString()), events::add);
        NewRequest message = message(Channel.EMAIL, "msg-1", attachment("ordine.pdf", "uno"));

        assertThatThrownBy(() -> service.register(message)).isInstanceOf(UncheckedIOException.class);
        assertThat(service.findAll()).isEmpty();
        assertThat(events).isEmpty();

        Files.delete(blocked);
        assertThat(service.register(message)).isPresent();
    }

    @Test
    void followsTheNormalPath() {
        UUID id = interpreted();
        service.markValidated(id, List.of(outcome(OutcomeStatus.VALIDATED)));
        service.markForwarded(id, outcomeId(id, 0));

        Request request = service.find(id);
        assertThat(request.status()).isEqualTo(RequestStatus.FORWARDED);
        assertThat(request.extractedText()).isEqualTo("testo");
        assertThat(request.interpretationJson()).isEqualTo("{}");
        assertThat(request.outcomes().getFirst().forwardingAttempts()).isEqualTo(1);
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
    void publishesOnlyAfterTheRequestIsUpdated() {
        List<RequestStatus> seen = new ArrayList<>();
        service = new RequestServiceImpl(new AttachmentStorage(dir.toString()), event -> {
            if (event instanceof RequestExtracted extracted) {
                seen.add(service.find(extracted.requestId()).status());
            }
        });
        UUID id = service.register(message(Channel.EMAIL, "msg-1")).orElseThrow();
        service.markExtracted(id, "testo");

        assertThat(seen).containsExactly(RequestStatus.EXTRACTED);
    }

    @Test
    void aRejectedStepChangesNothing() {
        UUID id = service.register(message(Channel.EMAIL, "msg-1")).orElseThrow();
        Request before = service.find(id);
        events.clear();

        assertThatThrownBy(() -> service.markInterpreted(id, "{}"))
                .isInstanceOf(InvalidTransitionException.class);
        assertThatThrownBy(() -> service.markValidated(id, List.of(outcome(OutcomeStatus.VALIDATED))))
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
    void withoutValidOutcomesNothingIsForwarded() {
        UUID id = interpreted();
        events.clear();
        service.markValidated(id, List.of(outcome(OutcomeStatus.NEEDS_REVIEW)));

        assertThat(service.find(id).status()).isEqualTo(RequestStatus.NEEDS_REVIEW);
        assertThat(events).isEmpty();
        UUID toReview = outcomeId(id, 0);
        assertThatThrownBy(() -> service.markForwarded(id, toReview))
                .isInstanceOf(InvalidTransitionException.class);
    }

    @Test
    void validationNeedsFromOneToThreeOutcomes() {
        UUID id = interpreted();

        assertThatThrownBy(() -> service.markValidated(id, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.markValidated(
                id, Collections.nCopies(4, outcome(OutcomeStatus.VALIDATED))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aRepeatedValidationCannotReplaceForwardedOutcomes() {
        UUID id = validated(2);
        service.markForwarded(id, outcomeId(id, 0));

        assertThatThrownBy(() -> service.markValidated(id, List.of(outcome(OutcomeStatus.VALIDATED))))
                .isInstanceOf(InvalidTransitionException.class);
        assertThat(service.find(id).outcomes().getFirst().status())
                .isEqualTo(OutcomeStatus.FORWARDED);
    }

    @Test
    void forwardsOneOutcomeAtATime() {
        UUID id = validated(2);
        UUID first = outcomeId(id, 0);

        service.markForwarded(id, first);
        assertThat(service.find(id).status()).isEqualTo(RequestStatus.VALIDATED);
        assertThatThrownBy(() -> service.markForwarded(id, first))
                .isInstanceOf(InvalidTransitionException.class);

        service.markForwarded(id, outcomeId(id, 1));
        assertThat(service.find(id).status()).isEqualTo(RequestStatus.FORWARDED);
    }

    @Test
    void onlyTheFailedOutcomeIsRetried() {
        UUID id = validated(2);
        service.markForwardingFailed(id, outcomeId(id, 0), "gestionale spento");
        service.markForwarded(id, outcomeId(id, 1));
        assertThat(service.find(id).status()).isEqualTo(RequestStatus.FORWARDING_FAILED);
        events.clear();

        assertThat(service.retryForwarding(id, MAX_ATTEMPTS)).isTrue();

        Request request = service.find(id);
        assertThat(request.status()).isEqualTo(RequestStatus.VALIDATED);
        assertThat(request.outcomes()).extracting(Outcome::status)
                .containsExactly(OutcomeStatus.VALIDATED, OutcomeStatus.FORWARDED);
        assertThat(request.outcomes().getFirst().forwardingError()).isEqualTo("gestionale spento");
        assertThat(events).containsExactly(new RequestValidated(id));

        service.markForwarded(id, outcomeId(id, 0));
        assertThat(service.find(id).status()).isEqualTo(RequestStatus.FORWARDED);
    }

    @Test
    void retriesStopAtTheMaximum() {
        UUID id = validated(1);
        UUID outcome = outcomeId(id, 0);
        for (int attempt = 1; attempt < MAX_ATTEMPTS; attempt++) {
            service.markForwardingFailed(id, outcome, "gestionale spento");
            assertThat(service.retryForwarding(id, MAX_ATTEMPTS)).isTrue();
        }
        service.markForwardingFailed(id, outcome, null);
        events.clear();

        assertThat(service.retryForwarding(id, MAX_ATTEMPTS)).isFalse();
        assertThat(service.find(id).status()).isEqualTo(RequestStatus.FORWARDING_FAILED);
        assertThat(service.find(id).outcomes().getFirst().forwardingAttempts())
                .isEqualTo(MAX_ATTEMPTS);
        assertThat(events).isEmpty();
    }

    @Test
    void processingAgainRemovesThePreviousOutcomes() {
        UUID id = validated(1);
        service.markInterpreted(id, "{\"nuovo\":true}");

        Request request = service.find(id);
        assertThat(request.status()).isEqualTo(RequestStatus.INTERPRETED);
        assertThat(request.interpretationJson()).isEqualTo("{\"nuovo\":true}");
        assertThat(request.outcomes()).isEmpty();
    }

    @Test
    void cannotProcessAgainAfterAForwardingAttempt() {
        UUID id = validated(1);
        service.markForwardingFailed(id, outcomeId(id, 0), "gestionale spento");
        service.retryForwarding(id, MAX_ATTEMPTS);

        assertThatThrownBy(() -> service.markInterpreted(id, "{}"))
                .isInstanceOf(InvalidTransitionException.class);
        assertThat(service.find(id).outcomes()).hasSize(1);
    }

    @Test
    void unknownIdsAreReported() {
        UUID unknown = UUID.randomUUID();
        UUID id = validated(1);

        assertThatThrownBy(() -> service.find(unknown))
                .isInstanceOf(RequestNotFoundException.class);
        assertThatThrownBy(() -> service.markExtracted(unknown, "testo"))
                .isInstanceOf(RequestNotFoundException.class);
        assertThatThrownBy(() -> service.markForwarded(id, unknown))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private UUID interpreted() {
        UUID id = service.register(message(Channel.EMAIL, "msg-1")).orElseThrow();
        service.markExtracted(id, "testo");
        service.markInterpreted(id, "{}");
        return id;
    }

    private UUID validated(int outcomes) {
        UUID id = interpreted();
        service.markValidated(id, Collections.nCopies(outcomes, outcome(OutcomeStatus.VALIDATED)));
        return id;
    }

    private UUID outcomeId(UUID requestId, int index) {
        return service.find(requestId).outcomes().get(index).id();
    }

    private static NewOutcome outcome(OutcomeStatus status) {
        return new NewOutcome(OutcomeType.ORDER, status, "{}", List.of(), List.of());
    }

    private static NewRequest message(
            Channel channel, String externalMessageId, NewAttachment... attachments) {
        return new NewRequest(channel, externalMessageId, "ordini@cliente-c001.example.com", "CLI-001",
                Instant.parse("2026-12-24T10:00:00Z"), "In allegato l'ordine", List.of(attachments));
    }

    private static NewAttachment attachment(String fileName, String content) {
        return new NewAttachment(fileName, "application/pdf", content.getBytes());
    }
}
