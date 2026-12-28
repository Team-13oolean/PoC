package io.app.ingestion;

import io.app.core.RequestService;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Scheduler periodico che interroga la casella e-mail configurata con ritardo fisso
 * tra la fine di un ciclo e l'inizio del successivo.
 */
public class EmailPollingScheduler {

    private static final Logger log = LoggerFactory.getLogger(EmailPollingScheduler.class);

    private final EmailMailboxClient mailboxClient;
    private final CustomerDirectoryClient customerDirectory;
    private final ObjectProvider<RequestService> requestServiceProvider;
    private volatile EmailIngestionService ingestionService;

    public EmailPollingScheduler(EmailIngestionService ingestionService) {
        this.ingestionService = Objects.requireNonNull(ingestionService, "ingestionService");
        this.mailboxClient = null;
        this.customerDirectory = null;
        this.requestServiceProvider = null;
    }

    EmailPollingScheduler(
            EmailMailboxClient mailboxClient,
            CustomerDirectoryClient customerDirectory,
            ObjectProvider<RequestService> requestServiceProvider) {
        this.mailboxClient = Objects.requireNonNull(mailboxClient, "mailboxClient");
        this.customerDirectory = Objects.requireNonNull(customerDirectory, "customerDirectory");
        this.requestServiceProvider = Objects.requireNonNull(requestServiceProvider, "requestServiceProvider");
    }

    @Scheduled(
            initialDelayString = "${app.ingestion.mail.initial-delay:PT2S}",
            fixedDelayString = "${app.ingestion.mail.poll-interval:PT5S}")
    public void poll() {
        EmailIngestionService service = resolveService();
        if (service == null) {
            log.debug("RequestService non ancora presente nel contesto: ciclo di polling e-mail ignorato");
            return;
        }
        service.pollMailbox();
    }

    private EmailIngestionService resolveService() {
        EmailIngestionService current = this.ingestionService;
        if (current != null) {
            return current;
        }
        if (requestServiceProvider == null) {
            return null;
        }
        synchronized (this) {
            if (this.ingestionService == null) {
                RequestService requestService = requestServiceProvider.getIfAvailable();
                if (requestService != null) {
                    this.ingestionService = new EmailIngestionService(
                            mailboxClient, customerDirectory, requestService);
                }
            }
            return this.ingestionService;
        }
    }
}
