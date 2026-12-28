package io.app.core;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Implementazione di {@link RequestService}: applica le regole sugli stati, salva su PostgreSQL con
 * {@link RequestRepository} e pubblica gli eventi.
 *
 * <p>Ogni metodo è una transazione: se qualcosa fallisce non resta nulla a metà. Chi modifica una
 * richiesta ne blocca prima la riga, quindi due modifiche alla stessa richiesta avvengono una dopo
 * l'altra. Gli eventi si pubblicano dentro la transazione, ma {@code @TransactionalEventListener} li
 * consegna ai moduli solo a salvataggio concluso.
 */
@Service
@Transactional
class RequestServiceImpl implements RequestService {

    private static final Logger log = LoggerFactory.getLogger(RequestServiceImpl.class);
    /** Usato quando manca il motivo: {@code getMessage()} di un'eccezione può essere null. */
    private static final String NO_REASON = "motivo non indicato";

    private final RequestRepository repository;
    private final AttachmentStorage attachmentStorage;
    private final ApplicationEventPublisher events;

    RequestServiceImpl(RequestRepository repository, AttachmentStorage attachmentStorage,
            ApplicationEventPublisher events) {
        this.repository = repository;
        this.attachmentStorage = attachmentStorage;
        this.events = events;
    }

    @Override
    public Optional<UUID> register(NewRequest request) {
        UUID id = UUID.randomUUID();
        if (!repository.insert(id, request, RequestStatus.RECEIVED)) {
            log.info("Messaggio {} scartato: già registrato", request.channel());
            return Optional.empty();
        }
        // Se un file non si salva, l'eccezione annulla anche l'inserimento della richiesta
        repository.insertAttachments(id, attachmentStorage.save(id, request.attachments()));
        logMove(id, null, RequestStatus.RECEIVED, null);
        events.publishEvent(new RequestReceived(id));
        return Optional.of(id);
    }

    @Override
    @Transactional(readOnly = true)
    public Request find(UUID requestId) {
        return repository.find(requestId)
                .orElseThrow(() -> new RequestNotFoundException(requestId));
    }

    @Override
    @Transactional(readOnly = true)
    public List<Request> findAll() {
        return repository.findAll();
    }

    @Override
    @Transactional(readOnly = true)
    public List<RequestLogEntry> history(UUID requestId) {
        List<RequestLogEntry> history = repository.history(requestId);
        // La registrazione scrive sempre la prima voce: senza voci la richiesta non esiste
        if (history.isEmpty()) {
            throw new RequestNotFoundException(requestId);
        }
        return history;
    }

    @Override
    public void markExtracted(UUID requestId, String extractedText) {
        Objects.requireNonNull(extractedText, "extractedText");
        Request request = lock(requestId);
        checkMove(request, RequestStatus.EXTRACTED);
        repository.saveExtractedText(requestId, extractedText);
        moveTo(request, RequestStatus.EXTRACTED, null);
        events.publishEvent(new RequestExtracted(requestId));
    }

    @Override
    public void markInterpreted(UUID requestId, String interpretationJson) {
        Objects.requireNonNull(interpretationJson, "interpretationJson");
        Request request = lock(requestId);
        checkMove(request, RequestStatus.INTERPRETED);
        repository.saveInterpretation(requestId, interpretationJson);
        moveTo(request, RequestStatus.INTERPRETED, null);
        events.publishEvent(new RequestInterpreted(requestId));
    }

    @Override
    public void markValidated(UUID requestId, Outcome outcome) {
        if (outcome.json() == null) {
            throw new IllegalArgumentException("Per l'inoltro serve il JSON");
        }
        saveOutcome(requestId, outcome, RequestStatus.VALIDATED);
        events.publishEvent(new RequestValidated(requestId));
    }

    @Override
    public void markNeedsReview(UUID requestId, Outcome outcome) {
        saveOutcome(requestId, outcome, RequestStatus.NEEDS_REVIEW);
    }

    @Override
    public void markFailed(UUID requestId, String reason) {
        Request request = lock(requestId);
        checkMove(request, RequestStatus.FAILED);
        moveTo(request, RequestStatus.FAILED, Objects.requireNonNullElse(reason, NO_REASON));
    }

    @Override
    public void markForwarded(UUID requestId) {
        saveForwarding(requestId, RequestStatus.FORWARDED, null);
    }

    @Override
    public void markForwardingFailed(UUID requestId, String reason) {
        saveForwarding(requestId, RequestStatus.FORWARDING_FAILED,
                Objects.requireNonNullElse(reason, NO_REASON));
    }

    @Override
    public boolean retryForwarding(UUID requestId, int maxAttempts) {
        Request request = lock(requestId);
        if (request.status() != RequestStatus.FORWARDING_FAILED
                || request.forwardingAttempts() >= maxAttempts) {
            return false;
        }
        moveTo(request, RequestStatus.VALIDATED, null);
        events.publishEvent(new RequestValidated(requestId));
        return true;
    }

    private void saveOutcome(UUID requestId, Outcome outcome, RequestStatus next) {
        Request request = lock(requestId);
        checkMove(request, next);
        repository.saveOutcome(requestId, outcome);
        moveTo(request, next, null);
    }

    private void saveForwarding(UUID requestId, RequestStatus next, String failureReason) {
        Request request = lock(requestId);
        checkMove(request, next);
        repository.saveForwardingAttempts(requestId, request.forwardingAttempts() + 1);
        moveTo(request, next, failureReason);
    }

    private Request lock(UUID requestId) {
        return repository.findAndLock(requestId)
                .orElseThrow(() -> new RequestNotFoundException(requestId));
    }

    private static void checkMove(Request request, RequestStatus next) {
        if (!request.status().canMoveTo(next)) {
            throw new InvalidTransitionException(request.id(), request.status(), next);
        }
    }

    /** @param failureReason motivo dell'errore, {@code null} se il passaggio non è un errore */
    private void moveTo(Request request, RequestStatus next, String failureReason) {
        repository.saveStatus(request.id(), next, failureReason);
        logMove(request.id(), request.status(), next, failureReason);
    }

    /** Annota il passaggio nello storico e nei log, senza dati del mittente. */
    private void logMove(UUID requestId, RequestStatus from, RequestStatus to, String detail) {
        repository.insertLogEntry(requestId, new RequestLogEntry(Instant.now(), from, to, detail));
        log.info("Richiesta {}: {} -> {}{}", requestId, from == null ? "nuova" : from, to,
                detail == null ? "" : " (" + detail + ")");
    }
}
