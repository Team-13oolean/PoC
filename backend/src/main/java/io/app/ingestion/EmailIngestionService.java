package io.app.ingestion;

import io.app.core.NewRequest;
import io.app.core.RequestService;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Servizio applicativo di acquisizione delle e-mail: coordina la lettura dalla casella,
 * lo scarto dei duplicati tramite {@code Message-ID}, la risoluzione del cliente in anagrafica
 * e la registrazione nel nucleo comune ({@link RequestService}).
 */
public class EmailIngestionService {

    private static final Logger log = LoggerFactory.getLogger(EmailIngestionService.class);

    private final EmailMailboxClient mailboxClient;
    private final CustomerDirectoryClient customerDirectory;
    private final RequestService requestService;
    private final Set<String> processedMessageIds = ConcurrentHashMap.newKeySet();

    public EmailIngestionService(
            EmailMailboxClient mailboxClient,
            CustomerDirectoryClient customerDirectory,
            RequestService requestService) {
        this.mailboxClient = Objects.requireNonNull(mailboxClient, "mailboxClient");
        this.customerDirectory = Objects.requireNonNull(customerDirectory, "customerDirectory");
        this.requestService = Objects.requireNonNull(requestService, "requestService");
    }

    /**
     * Esegue un ciclo di lettura della casella e-mail.
     *
     * <p>Eventuali errori di accesso alla casella vengono registrati nei log senza propagare
     * eccezioni, così che lo scheduler possa riprendere al ciclo successivo senza perdere
     * le richieste già acquisite (requisito {@code R7-F-O} / {@code UC 6}).
     *
     * @return numero di nuove richieste registrate nel nucleo comune durante questo ciclo
     */
    public int pollMailbox() {
        AtomicInteger acquiredCount = new AtomicInteger();
        try {
            mailboxClient.poll(email -> {
                if (ingestEmail(email).isPresent()) {
                    acquiredCount.incrementAndGet();
                }
            });
        } catch (Exception e) {
            log.error("Errore di accesso alla casella e-mail: il monitoraggio riprenderà al ciclo successivo", e);
        }
        return acquiredCount.get();
    }

    /**
     * Registra nel nucleo comune una singola e-mail acquisita, scartando i duplicati
     * e marcando come {@code FAILED} le richieste con allegati non supportati o non leggibili.
     *
     * @return l'ID della richiesta registrata, oppure vuoto se il messaggio è un duplicato
     */
    public Optional<UUID> ingestEmail(IncomingEmail email) {
        Objects.requireNonNull(email, "email");

        if (processedMessageIds.contains(email.messageId())) {
            log.info("E-mail duplicata scartata (già acquisita nella sessione): messageId={}, sender={}",
                    email.messageId(), email.sender());
            return Optional.empty();
        }

        String customerId = customerDirectory.findCustomerIdByEmail(email.sender()).orElse(null);
        NewRequest newRequest = EmailRequestMapper.toNewRequest(email, customerId);

        Optional<UUID> registeredId = requestService.register(newRequest);
        processedMessageIds.add(email.messageId());

        if (registeredId.isEmpty()) {
            log.info("E-mail duplicata scartata dal nucleo comune: messageId={}, sender={}",
                    email.messageId(), email.sender());
            return Optional.empty();
        }

        UUID requestId = registeredId.get();
        if (!email.attachmentErrors().isEmpty()) {
            String reason = email.attachmentErrors().stream()
                    .map(AttachmentError::reason)
                    .collect(Collectors.joining("; "));
            log.warn("Richiesta e-mail {} marcata come FAILED per anomalia sugli allegati (messageId={}): {}",
                    requestId, email.messageId(), reason);
            requestService.markFailed(requestId, reason);
            return Optional.of(requestId);
        }

        log.info("Richiesta e-mail acquisita in stato RECEIVED: id={}, messageId={}, sender={}, customerId={}, attachments={}",
                requestId, email.messageId(), email.sender(), customerId, email.attachments().size());
        return Optional.of(requestId);
    }
}
