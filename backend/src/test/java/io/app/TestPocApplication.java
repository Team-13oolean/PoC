package io.app;

import static org.springframework.web.servlet.function.RouterFunctions.route;

import io.app.core.Attachment;
import io.app.core.InvalidTransitionException;
import io.app.core.NewAttachment;
import io.app.core.NewRequest;
import io.app.core.Outcome;
import io.app.core.Request;
import io.app.core.RequestLogEntry;
import io.app.core.RequestNotFoundException;
import io.app.core.RequestReceived;
import io.app.core.RequestService;
import io.app.core.RequestStatus;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.event.EventListener;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerResponse;

/**
 * Punto di avvio locale per provare il modulo di acquisizione dal vivo con
 * {@code ./mvnw spring-boot:test-run} contro Mailpit e WireMock, finché non è presente
 * l'implementazione persistente di {@link RequestService} (#2) e la pagina di monitoraggio (#16).
 */
public class TestPocApplication {

    public static void main(String[] args) {
        SpringApplication.from(PocApplication::main)
                .with(LocalDemoConfig.class)
                .run(args);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class LocalDemoConfig {

        @Bean
        @ConditionalOnMissingBean(RequestService.class)
        RequestService demoInMemoryRequestService(ApplicationEventPublisher publisher) {
            return new DemoInMemoryRequestService(publisher, Path.of("..", "data", "incoming_raw"));
        }

        @Bean
        DemoEventLogger demoEventLogger() {
            return new DemoEventLogger();
        }

        @Bean
        RouterFunction<ServerResponse> demoRequestRoutes(RequestService requestService) {
            return route()
                    .GET("/api/demo/requests", req -> {
                        List<RequestView> views = requestService.findAll().stream()
                                .sorted(Comparator.comparing(Request::receivedAt).reversed())
                                .map(item -> toView(item, requestService.history(item.id())))
                                .toList();
                        return ServerResponse.ok().body(views);
                    })
                    .GET("/api/demo/requests/{id}", req -> {
                        try {
                            UUID id = UUID.fromString(req.pathVariable("id"));
                            Request found = requestService.find(id);
                            return ServerResponse.ok().body(toView(found, requestService.history(id)));
                        } catch (IllegalArgumentException | RequestNotFoundException e) {
                            return ServerResponse.notFound().build();
                        }
                    })
                    .build();
        }

        private static RequestView toView(Request request, List<RequestLogEntry> history) {
            List<AttachmentView> attachments = request.attachments().stream()
                    .map(att -> new AttachmentView(
                            att.fileName(),
                            att.contentType(),
                            att.path().toAbsolutePath().normalize().toString()))
                    .toList();
            return new RequestView(
                    request.id(),
                    request.status(),
                    request.channel().name(),
                    request.externalMessageId(),
                    request.sender(),
                    request.customerId(),
                    request.receivedAt(),
                    request.content(),
                    request.failureReason(),
                    attachments,
                    history);
        }
    }

    static class DemoEventLogger {

        private static final Logger log = LoggerFactory.getLogger(DemoEventLogger.class);

        @EventListener
        void on(RequestReceived event) {
            log.info("[DEMO-EVENT] Pubblicato evento RequestReceived(requestId={})", event.requestId());
        }
    }

    record AttachmentView(String fileName, String contentType, String savedPath) {
    }

    record RequestView(
            UUID id,
            RequestStatus status,
            String channel,
            String externalMessageId,
            String sender,
            String customerId,
            Instant receivedAt,
            String content,
            String failureReason,
            List<AttachmentView> attachments,
            List<RequestLogEntry> history) {
    }

    /**
     * Implementazione in-memory di {@link RequestService} ad uso esclusivamente locale:
     * salva gli allegati ricevuti in {@code data/incoming_raw/} (ignorata da Git).
     */
    static class DemoInMemoryRequestService implements RequestService {

        private static final Logger log = LoggerFactory.getLogger(DemoInMemoryRequestService.class);

        private final ApplicationEventPublisher publisher;
        private final Path attachmentRoot;
        private final Map<UUID, Request> requests = new ConcurrentHashMap<>();
        private final Map<String, UUID> dedupIndex = new ConcurrentHashMap<>();
        private final Map<UUID, List<RequestLogEntry>> historyMap = new ConcurrentHashMap<>();

        DemoInMemoryRequestService(ApplicationEventPublisher publisher, Path attachmentRoot) {
            this.publisher = publisher;
            this.attachmentRoot = attachmentRoot;
            try {
                Files.createDirectories(attachmentRoot);
            } catch (IOException e) {
                throw new UncheckedIOException("Impossibile creare la cartella allegati " + attachmentRoot, e);
            }
        }

        @Override
        public Optional<UUID> register(NewRequest newRequest) {
            String dedupKey = newRequest.channel().name() + ":" + newRequest.externalMessageId();
            UUID candidateId = UUID.randomUUID();
            if (dedupIndex.putIfAbsent(dedupKey, candidateId) != null) {
                return Optional.empty();
            }

            List<Attachment> savedAttachments = saveAttachments(candidateId, newRequest.attachments());
            Request request = new Request(
                    candidateId,
                    newRequest.channel(),
                    newRequest.externalMessageId(),
                    newRequest.sender(),
                    newRequest.customerId(),
                    newRequest.receivedAt(),
                    newRequest.content(),
                    savedAttachments,
                    RequestStatus.RECEIVED,
                    null,
                    null,
                    null,
                    null,
                    0);
            requests.put(candidateId, request);
            historyMap.put(candidateId, new CopyOnWriteArrayList<>(
                    List.of(new RequestLogEntry(Instant.now(), null, RequestStatus.RECEIVED, null))));
            log.info("[DEMO-CORE] Richiesta salvata: id={}, status=RECEIVED, sender={}, customerId={}, allegati={}",
                    candidateId, request.sender(), request.customerId(), savedAttachments.size());
            publisher.publishEvent(new RequestReceived(candidateId));
            return Optional.of(candidateId);
        }

        @Override
        public Request find(UUID requestId) {
            Request found = requests.get(requestId);
            if (found == null) {
                throw new RequestNotFoundException(requestId);
            }
            return found;
        }

        @Override
        public List<Request> findAll() {
            return new ArrayList<>(requests.values());
        }

        @Override
        public List<RequestLogEntry> history(UUID requestId) {
            List<RequestLogEntry> entries = historyMap.get(requestId);
            if (entries == null) {
                throw new RequestNotFoundException(requestId);
            }
            return List.copyOf(entries);
        }

        @Override
        public void markExtracted(UUID requestId, String extractedText) {
            throw new UnsupportedOperationException("Non implementato nello stub demo locale");
        }

        @Override
        public void markInterpreted(UUID requestId, String interpretationJson) {
            throw new UnsupportedOperationException("Non implementato nello stub demo locale");
        }

        @Override
        public void markValidated(UUID requestId, Outcome outcome) {
            throw new UnsupportedOperationException("Non implementato nello stub demo locale");
        }

        @Override
        public void markNeedsReview(UUID requestId, Outcome outcome) {
            throw new UnsupportedOperationException("Non implementato nello stub demo locale");
        }

        @Override
        public void markForwarded(UUID requestId) {
            throw new UnsupportedOperationException("Non implementato nello stub demo locale");
        }

        @Override
        public void markFailed(UUID requestId, String reason) {
            Request current = find(requestId);
            if (!current.status().canMoveTo(RequestStatus.FAILED)) {
                throw new InvalidTransitionException(requestId, current.status(), RequestStatus.FAILED);
            }
            Request updated = new Request(
                    current.id(),
                    current.channel(),
                    current.externalMessageId(),
                    current.sender(),
                    current.customerId(),
                    current.receivedAt(),
                    current.content(),
                    current.attachments(),
                    RequestStatus.FAILED,
                    reason,
                    current.extractedText(),
                    current.interpretationJson(),
                    current.outcome(),
                    current.forwardingAttempts());
            requests.put(requestId, updated);
            historyMap.get(requestId).add(
                    new RequestLogEntry(Instant.now(), current.status(), RequestStatus.FAILED, reason));
            log.warn("[DEMO-CORE] Richiesta {} passata a FAILED: {}", requestId, reason);
        }

        @Override
        public void markForwardingFailed(UUID requestId, String reason) {
            throw new UnsupportedOperationException("Non implementato nello stub demo locale");
        }

        @Override
        public boolean retryForwarding(UUID requestId, int maxAttempts) {
            throw new UnsupportedOperationException("Non implementato nello stub demo locale");
        }

        private List<Attachment> saveAttachments(UUID requestId, List<NewAttachment> incoming) {
            List<Attachment> saved = new ArrayList<>();
            for (NewAttachment att : incoming) {
                String safeName = Path.of(att.fileName()).getFileName().toString();
                Path target = attachmentRoot.resolve(requestId + "_" + safeName);
                try {
                    Files.write(target, att.content());
                } catch (IOException e) {
                    throw new UncheckedIOException("Errore salvataggio allegato " + safeName, e);
                }
                saved.add(new Attachment(att.fileName(), att.contentType(), target));
            }
            return List.copyOf(saved);
        }
    }
}
