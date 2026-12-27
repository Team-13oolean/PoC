package io.app.core;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * Implementazione di {@link RequestService}. Per ora le richieste stanno in memoria e si perdono al
 * riavvio, solo gli allegati restano su disco: con il database cambierà il modo di conservarle, non
 * le regole.
 *
 * <p>Ogni modifica avviene con il lock, che qui fa le veci della transazione; i controlli precedono
 * le modifiche, quindi un'operazione rifiutata non lascia nulla a metà. Gli eventi si pubblicano
 * dopo aver rilasciato il lock, così chi li riceve trova la richiesta già aggiornata.
 */
@Service
class RequestServiceImpl implements RequestService {

    private static final Logger log = LoggerFactory.getLogger(RequestServiceImpl.class);
    private static final int MAX_OUTCOMES = 3;
    /** Usato quando manca il motivo: {@code getMessage()} di un'eccezione può essere null. */
    private static final String NO_REASON = "motivo non indicato";

    private final Object lock = new Object();
    private final Map<UUID, StoredRequest> requests = new LinkedHashMap<>();
    private final Map<MessageKey, UUID> registeredMessages = new HashMap<>();
    private final AttachmentStorage attachmentStorage;
    private final ApplicationEventPublisher events;

    RequestServiceImpl(AttachmentStorage attachmentStorage, ApplicationEventPublisher events) {
        this.attachmentStorage = attachmentStorage;
        this.events = events;
    }

    @Override
    public Optional<UUID> register(NewRequest request) {
        MessageKey message = new MessageKey(request.channel(), request.externalMessageId());
        UUID id = UUID.randomUUID();
        synchronized (lock) {
            UUID existing = registeredMessages.get(message);
            if (existing != null) {
                log.info("Messaggio {} scartato: già registrato come richiesta {}",
                        request.channel(), existing);
                return Optional.empty();
            }
            // Prima i file: se il salvataggio fallisce il messaggio non risulta registrato
            List<Attachment> attachments = attachmentStorage.save(id, request.attachments());
            StoredRequest stored = new StoredRequest(id, request, attachments);
            stored.moveTo(RequestStatus.RECEIVED, null);
            requests.put(id, stored);
            registeredMessages.put(message, id);
        }
        events.publishEvent(new RequestReceived(id));
        return Optional.of(id);
    }

    @Override
    public Request find(UUID requestId) {
        synchronized (lock) {
            return stored(requestId).snapshot();
        }
    }

    @Override
    public List<Request> findAll() {
        synchronized (lock) {
            return requests.values().stream().map(StoredRequest::snapshot).toList();
        }
    }

    @Override
    public List<RequestLogEntry> history(UUID requestId) {
        synchronized (lock) {
            return List.copyOf(stored(requestId).history);
        }
    }

    @Override
    public void markExtracted(UUID requestId, String extractedText) {
        Objects.requireNonNull(extractedText, "extractedText");
        synchronized (lock) {
            StoredRequest request = stored(requestId);
            request.checkMove(RequestStatus.EXTRACTED);
            request.extractedText = extractedText;
            request.moveTo(RequestStatus.EXTRACTED, null);
        }
        events.publishEvent(new RequestExtracted(requestId));
    }

    @Override
    public void markInterpreted(UUID requestId, String interpretationJson) {
        Objects.requireNonNull(interpretationJson, "interpretationJson");
        synchronized (lock) {
            StoredRequest request = stored(requestId);
            request.checkMove(RequestStatus.INTERPRETED);
            // Rielaborare dopo un tentativo di invio potrebbe far arrivare due volte lo stesso ordine
            if (request.outcomes.stream().anyMatch(o -> o.forwardingAttempts() > 0)) {
                throw new InvalidTransitionException(
                        requestId, request.status, RequestStatus.INTERPRETED);
            }
            boolean again = request.status != RequestStatus.EXTRACTED;
            request.interpretationJson = interpretationJson;
            request.outcomes = List.of();
            request.moveTo(RequestStatus.INTERPRETED, again ? "Rielaborazione" : null);
        }
        events.publishEvent(new RequestInterpreted(requestId));
    }

    @Override
    public void markValidated(UUID requestId, List<NewOutcome> outcomes) {
        if (outcomes.isEmpty() || outcomes.size() > MAX_OUTCOMES) {
            throw new IllegalArgumentException(
                    "Servono da 1 a " + MAX_OUTCOMES + " esiti, ricevuti " + outcomes.size());
        }
        RequestStatus next = RequestStatus.fromOutcomes(
                outcomes.stream().map(NewOutcome::status).toList());
        synchronized (lock) {
            StoredRequest request = stored(requestId);
            // canMoveTo non basta: ammette VALIDATED -> VALIDATED, e un evento ripetuto cancellerebbe
            // gli esiti già inoltrati
            if (request.status != RequestStatus.INTERPRETED) {
                throw new InvalidTransitionException(requestId, request.status, next);
            }
            request.outcomes = outcomes.stream().map(RequestServiceImpl::toOutcome).toList();
            request.moveTo(next, null);
        }
        if (next == RequestStatus.VALIDATED) {
            events.publishEvent(new RequestValidated(requestId));
        }
    }

    @Override
    public void markForwarded(UUID requestId, UUID outcomeId) {
        synchronized (lock) {
            StoredRequest request = stored(requestId);
            request.checkForwarding(outcomeId, OutcomeStatus.FORWARDED);
            request.updateOutcomes(
                    o -> o.id().equals(outcomeId),
                    o -> withForwarding(o, OutcomeStatus.FORWARDED, o.forwardingError(),
                            o.forwardingAttempts() + 1),
                    "Esito " + outcomeId + " inoltrato");
        }
    }

    @Override
    public void markFailed(UUID requestId, String reason) {
        String detail = Objects.requireNonNullElse(reason, NO_REASON);
        synchronized (lock) {
            StoredRequest request = stored(requestId);
            request.checkMove(RequestStatus.FAILED);
            request.failureReason = detail;
            request.moveTo(RequestStatus.FAILED, detail);
        }
    }

    @Override
    public void markForwardingFailed(UUID requestId, UUID outcomeId, String reason) {
        String error = Objects.requireNonNullElse(reason, NO_REASON);
        synchronized (lock) {
            StoredRequest request = stored(requestId);
            request.checkForwarding(outcomeId, OutcomeStatus.FORWARDING_FAILED);
            request.updateOutcomes(
                    o -> o.id().equals(outcomeId),
                    o -> withForwarding(o, OutcomeStatus.FORWARDING_FAILED, error,
                            o.forwardingAttempts() + 1),
                    "Esito " + outcomeId + " non inoltrato: " + error);
        }
    }

    @Override
    public boolean retryForwarding(UUID requestId, int maxAttempts) {
        synchronized (lock) {
            StoredRequest request = stored(requestId);
            if (request.outcomes.stream().noneMatch(o -> o.canBeRetried(maxAttempts))) {
                return false;
            }
            request.updateOutcomes(
                    o -> o.canBeRetried(maxAttempts),
                    o -> withForwarding(o, OutcomeStatus.VALIDATED, o.forwardingError(),
                            o.forwardingAttempts()),
                    "Nuovo tentativo di inoltro");
        }
        events.publishEvent(new RequestValidated(requestId));
        return true;
    }

    private StoredRequest stored(UUID requestId) {
        StoredRequest request = requests.get(requestId);
        if (request == null) {
            throw new RequestNotFoundException(requestId);
        }
        return request;
    }

    private static Outcome toOutcome(NewOutcome outcome) {
        return new Outcome(UUID.randomUUID(), outcome.type(), outcome.status(), outcome.json(),
                outcome.errors(), outcome.warnings(), null, 0);
    }

    private static Outcome withForwarding(
            Outcome outcome, OutcomeStatus status, String error, int attempts) {
        return new Outcome(outcome.id(), outcome.type(), status, outcome.json(), outcome.errors(),
                outcome.warnings(), error, attempts);
    }

    /** Identifica un messaggio: lo stesso ID può esistere in due canali diversi. */
    private record MessageKey(Channel channel, String externalMessageId) {
    }

    /** Dati modificabili di una richiesta: si usano solo con il lock e non escono dalla classe. */
    private static final class StoredRequest {

        private final UUID id;
        private final Channel channel;
        private final String externalMessageId;
        private final String sender;
        private final String customerId;
        private final Instant receivedAt;
        private final String content;
        private final List<Attachment> attachments;
        private final List<RequestLogEntry> history = new ArrayList<>();

        private RequestStatus status;
        private String failureReason;
        private String extractedText;
        private String interpretationJson;
        private List<Outcome> outcomes = List.of();

        StoredRequest(UUID id, NewRequest request, List<Attachment> attachments) {
            this.id = id;
            this.channel = request.channel();
            this.externalMessageId = request.externalMessageId();
            this.sender = request.sender();
            this.customerId = request.customerId();
            this.receivedAt = request.receivedAt();
            this.content = request.content();
            this.attachments = attachments;
        }

        Request snapshot() {
            return new Request(id, channel, externalMessageId, sender, customerId, receivedAt,
                    content, attachments, status, failureReason, extractedText, interpretationJson,
                    outcomes);
        }

        void checkMove(RequestStatus next) {
            if (!status.canMoveTo(next)) {
                throw new InvalidTransitionException(id, status, next);
            }
        }

        void checkForwarding(UUID outcomeId, OutcomeStatus next) {
            Outcome outcome = outcomes.stream()
                    .filter(o -> o.id().equals(outcomeId))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException(
                            "La richiesta " + id + " non ha l'esito " + outcomeId));
            if (!outcome.status().canBeForwarded()) {
                throw new InvalidTransitionException(id, outcomeId, outcome.status(), next);
            }
        }

        /** Cambia gli esiti scelti e ricalcola lo stato della richiesta. */
        void updateOutcomes(
                Predicate<Outcome> selected, UnaryOperator<Outcome> change, String detail) {
            List<Outcome> updated = outcomes.stream()
                    .map(o -> selected.test(o) ? change.apply(o) : o)
                    .toList();
            RequestStatus next = RequestStatus.fromOutcomes(
                    updated.stream().map(Outcome::status).toList());
            checkMove(next);
            outcomes = updated;
            moveTo(next, detail);
        }

        /** Cambia lo stato e lo annota nello storico e nei log, senza dati del mittente. */
        void moveTo(RequestStatus next, String detail) {
            history.add(new RequestLogEntry(Instant.now(), status, next, detail));
            log.info("Richiesta {}: {} -> {}{}", id, status == null ? "nuova" : status, next,
                    detail == null ? "" : " (" + detail + ")");
            status = next;
        }
    }
}
