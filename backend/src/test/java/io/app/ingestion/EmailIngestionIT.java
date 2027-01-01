package io.app.ingestion;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.icegreen.greenmail.user.GreenMailUser;
import com.icegreen.greenmail.util.GreenMail;
import com.icegreen.greenmail.util.ServerSetup;
import com.icegreen.greenmail.util.ServerSetupTest;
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
import jakarta.activation.DataHandler;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import jakarta.mail.util.ByteArrayDataSource;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.context.event.EventListener;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Test di integrazione del modulo di acquisizione e-mail (TI-1): verifica lettura automatica
 * da casella di prova (IMAP e POP3 con GreenMail), risoluzione anagrafica con WireMock,
 * scarto duplicati, salvataggio nel core in stato RECEIVED e pubblicazione di {@link RequestReceived}.
 */
@SpringBootTest
@Import(EmailIngestionIT.CoreStubConfig.class)
class EmailIngestionIT {

    private static final String MAILBOX_ADDRESS = "acquisizione@azienda.example.com";
    private static final String MAILBOX_USER = "aira";
    private static final String MAIL_AUTH = "aira_test_credentials";
    private static final String SENDER_C001 = "ordini@cliente-c001.example.com";

    private static final GreenMail greenMail = startGreenMail();
    private static final WireMockServer wireMock = startWireMock();

    @Autowired
    private InMemoryRequestService requestService;

    @Autowired
    private ReceivedEventCollector eventCollector;

    @Autowired
    private CustomerDirectoryClient customerDirectoryClient;

    private static GreenMail startGreenMail() {
        GreenMail server = new GreenMail(new ServerSetup[] {
            ServerSetupTest.SMTP.dynamicPort(),
            ServerSetupTest.POP3.dynamicPort(),
            ServerSetupTest.IMAP.dynamicPort()
        });
        server.start();
        server.setUser(MAILBOX_ADDRESS, MAILBOX_USER, MAIL_AUTH);
        return server;
    }

    private static WireMockServer startWireMock() {
        WireMockServer server = new WireMockServer(wireMockConfig().dynamicPort());
        server.start();
        server.stubFor(get(urlPathEqualTo("/api/v1/anagrafica/contatti"))
                .withQueryParam("email", equalTo(SENDER_C001))
                .willReturn(okJson("""
                        {
                          "codiceCliente": "CLI-001",
                          "denominazione": "Organizzazione Cliente C001",
                          "localita": "Sede Operativa Nord",
                          "attivo": true,
                          "tenantId": "tenant-demo"
                        }
                        """)));
        return server;
    }

    @AfterAll
    static void stopServers() {
        wireMock.stop();
        greenMail.stop();
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("app.ingestion.mail.enabled", () -> true);
        registry.add("app.ingestion.mail.protocol", () -> "imap");
        registry.add("app.ingestion.mail.host", () -> "127.0.0.1");
        registry.add("app.ingestion.mail.port", () -> greenMail.getImap().getPort());
        registry.add("app.ingestion.mail.username", () -> MAILBOX_USER);
        registry.add("app.ingestion.mail.password", () -> MAIL_AUTH);
        registry.add("app.ingestion.mail.initial-delay", () -> "PT0.1S");
        registry.add("app.ingestion.mail.poll-interval", () -> "PT0.15S");
        registry.add("app.ingestion.mail.connect-timeout", () -> "1s");
        registry.add("app.ingestion.mail.read-timeout", () -> "1s");
        registry.add("app.ingestion.anagrafica.base-url", () -> wireMock.baseUrl());
    }

    @BeforeEach
    void resetState() throws Exception {
        greenMail.purgeEmailFromAllMailboxes();
        requestService.clear();
        eventCollector.clear();
    }

    @Test
    void ti1_automaticallyReadsEmailWithPdfAttachmentViaImapAndPublishesEvent() throws Exception {
        byte[] pdfBytes = Files.readAllBytes(Path.of("..", "samples", "synthetic", "ordine_sintetico_001.pdf"));
        String messageId = "<ti1-order-001@cliente-c001.example.com>";

        sendEmailWithAttachment(
                SENDER_C001,
                "Ordine materiale reparto assemblaggio",
                "In allegato l'ordine PDF sintetico di prova.",
                messageId,
                "ordine_sintetico_001.pdf",
                "application/pdf",
                pdfBytes);

        awaitUntil(Duration.ofSeconds(5), () -> findByMessageId(messageId).isPresent());

        Request saved = findByMessageId(messageId).orElseThrow();
        assertThat(saved.status()).isEqualTo(RequestStatus.RECEIVED);
        assertThat(saved.sender()).isEqualTo(SENDER_C001);
        assertThat(saved.customerId()).isEqualTo("CLI-001");
        assertThat(saved.content()).contains("Oggetto: Ordine materiale reparto assemblaggio");
        assertThat(saved.content()).contains("In allegato l'ordine PDF sintetico di prova.");
        assertThat(saved.attachments()).hasSize(1);
        assertThat(saved.attachments().getFirst().fileName()).isEqualTo("ordine_sintetico_001.pdf");
        assertThat(saved.attachments().getFirst().contentType()).isEqualTo("application/pdf");
        assertThat(Files.readAllBytes(saved.attachments().getFirst().path())).isEqualTo(pdfBytes);

        assertThat(eventCollector.receivedIds().stream().filter(saved.id()::equals).count()).isEqualTo(1);
    }

    @Test
    void doesNotCreateDuplicateRequestsAcrossPollingCyclesOrRepeatedMessageId() throws Exception {
        byte[] pdfBytes = Files.readAllBytes(Path.of("..", "samples", "synthetic", "ordine_sintetico_001.pdf"));
        String duplicateMessageId = "<ti1-dup-001@cliente-c001.example.com>";

        sendEmailWithAttachment(
                SENDER_C001,
                "Ordine duplicato test",
                "Prima copia",
                duplicateMessageId,
                "ordine_sintetico_001.pdf",
                "application/pdf",
                pdfBytes);

        awaitUntil(Duration.ofSeconds(5), () -> findByMessageId(duplicateMessageId).isPresent());
        UUID firstId = findByMessageId(duplicateMessageId).orElseThrow().id();

        // Invio di una seconda e-mail con lo stesso Message-ID
        sendEmailWithAttachment(
                SENDER_C001,
                "Ordine duplicato test",
                "Seconda copia con stesso Message-ID",
                duplicateMessageId,
                "ordine_sintetico_001.pdf",
                "application/pdf",
                pdfBytes);

        // Attesa di alcuni cicli dello scheduler per confermare l'assenza di duplicati
        Thread.sleep(600);

        List<Request> matching = requestService.findAll().stream()
                .filter(request -> duplicateMessageId.equals(request.externalMessageId()))
                .toList();
        assertThat(matching).hasSize(1);
        assertThat(matching.getFirst().id()).isEqualTo(firstId);
        assertThat(eventCollector.receivedIds().stream().filter(firstId::equals).count()).isEqualTo(1);
    }

    @Test
    void marksRequestAsFailedWhenUnsupportedAttachmentIsReceived() throws Exception {
        String badMessageId = "<ti1-bad-att@cliente-c001.example.com>";
        sendEmailWithAttachment(
                SENDER_C001,
                "Ordine in formato non ammesso",
                "Alleghiamo un archivio compresso.",
                badMessageId,
                "ordine.zip",
                "application/zip",
                new byte[] {0x50, 0x4B, 0x03, 0x04});

        awaitUntil(Duration.ofSeconds(5), () -> findByMessageId(badMessageId)
                .map(req -> req.status() == RequestStatus.FAILED)
                .orElse(false));

        Request failed = findByMessageId(badMessageId).orElseThrow();
        assertThat(failed.status()).isEqualTo(RequestStatus.FAILED);
        assertThat(failed.failureReason()).contains("application/zip", "ordine.zip");
        assertThat(requestService.history(failed.id()))
                .extracting(RequestLogEntry::to)
                .containsExactly(RequestStatus.RECEIVED, RequestStatus.FAILED);
    }

    @Test
    void readsEmailViaPop3AndSkipsDuplicatesOnSubsequentPolls() throws Exception {
        byte[] pdfBytes = Files.readAllBytes(Path.of("..", "samples", "synthetic", "ordine_sintetico_001.pdf"));
        String pop3MessageId = "<ti1-pop3-001@cliente-c001.example.com>";

        // Crea una casella separata dedicata alla verifica POP3 così lo scheduler IMAP non la legge
        String pop3Address = "pop3-test@azienda.example.com";
        String pop3User = "aira_pop3";
        greenMail.setUser(pop3Address, pop3User, MAIL_AUTH);

        EmailIngestionProperties pop3Props = new EmailIngestionProperties(
                true,
                "pop3",
                "127.0.0.1",
                greenMail.getPop3().getPort(),
                pop3User,
                MAIL_AUTH,
                "INBOX",
                Duration.ofSeconds(1),
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                10 * 1024 * 1024,
                List.of("application/pdf"));
        JakartaEmailMailboxClient pop3Client = new JakartaEmailMailboxClient(
                pop3Props,
                new MimeEmailParser(pop3Props, Clock.systemUTC()));
        EmailIngestionService pop3Service = new EmailIngestionService(
                pop3Client,
                customerDirectoryClient,
                requestService);

        sendEmailWithAttachmentTo(
                SENDER_C001,
                pop3Address,
                "Ordine POP3 locale",
                "Test compatibilità POP3 (Mailpit).",
                pop3MessageId,
                "ordine_sintetico_001.pdf",
                "application/pdf",
                pdfBytes);

        int firstPoll = pop3Service.pollMailbox();
        int secondPoll = pop3Service.pollMailbox();

        assertThat(firstPoll).isEqualTo(1);
        assertThat(secondPoll).isEqualTo(0);

        Request saved = findByMessageId(pop3MessageId).orElseThrow();
        assertThat(saved.status()).isEqualTo(RequestStatus.RECEIVED);
        assertThat(saved.customerId()).isEqualTo("CLI-001");
        assertThat(eventCollector.receivedIds().stream().filter(saved.id()::equals).count()).isEqualTo(1);
    }

    @Test
    void acquiresValidEmailsEvenWhenMailboxContainsMalformedFromHeader() throws Exception {
        byte[] pdfBytes = Files.readAllBytes(Path.of("..", "samples", "synthetic", "ordine_sintetico_001.pdf"));

        // 1. Caso IMAP su casella dedicata (evita interferenze con lo scheduler in background tra test)
        String imapAddress = "imap-malformed@azienda.example.com";
        String imapUserLogin = "aira_imap_malformed";
        GreenMailUser imapUser = greenMail.setUser(imapAddress, imapUserLogin, MAIL_AUTH);

        String malformedImapId = "<ti1-malformed-imap@cliente.example.com>";
        String validImapId = "<ti1-after-malformed-imap@cliente-c001.example.com>";

        MimeMessage malformedImap = buildMalformedFromMessage(malformedImapId);
        assertThatThrownBy(malformedImap::getFrom).isInstanceOf(AddressException.class);
        imapUser.deliver(malformedImap);

        sendEmailWithAttachmentTo(
                SENDER_C001,
                imapAddress,
                "Ordine valido dopo e-mail malformata (IMAP)",
                "Questo messaggio deve essere acquisito normalmente.",
                validImapId,
                "ordine_sintetico_001.pdf",
                "application/pdf",
                pdfBytes);

        EmailIngestionProperties imapProps = new EmailIngestionProperties(
                true,
                "imap",
                "127.0.0.1",
                greenMail.getImap().getPort(),
                imapUserLogin,
                MAIL_AUTH,
                "INBOX",
                Duration.ofSeconds(1),
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                10 * 1024 * 1024,
                List.of("application/pdf"));
        EmailIngestionService imapService = new EmailIngestionService(
                new JakartaEmailMailboxClient(imapProps, new MimeEmailParser(imapProps, Clock.systemUTC())),
                customerDirectoryClient,
                requestService);

        assertThat(imapService.pollMailbox()).isEqualTo(1);
        assertThat(imapService.pollMailbox()).isEqualTo(0);

        Request savedImap = findByMessageId(validImapId).orElseThrow();
        assertThat(savedImap.status()).isEqualTo(RequestStatus.RECEIVED);
        assertThat(savedImap.customerId()).isEqualTo("CLI-001");
        assertThat(findByMessageId(malformedImapId)).isEmpty();
        assertThat(eventCollector.receivedIds().stream().filter(savedImap.id()::equals).count()).isEqualTo(1);

        // 2. Caso POP3 (come Mailpit in locale): il messaggio #1 malformato resta in testa tra i cicli
        String pop3Address = "pop3-malformed@azienda.example.com";
        String pop3UserLogin = "aira_pop3_malformed";
        GreenMailUser pop3User = greenMail.setUser(pop3Address, pop3UserLogin, MAIL_AUTH);

        String malformedPop3Id = "<ti1-malformed-pop3@cliente.example.com>";
        String validPop3Id = "<ti1-after-malformed-pop3@cliente-c001.example.com>";

        MimeMessage malformedPop3 = buildMalformedFromMessage(malformedPop3Id);
        assertThatThrownBy(malformedPop3::getFrom).isInstanceOf(AddressException.class);
        pop3User.deliver(malformedPop3);

        sendEmailWithAttachmentTo(
                SENDER_C001,
                pop3Address,
                "Ordine valido dopo e-mail malformata (POP3)",
                "Anche con POP3 il messaggio malformato non deve bloccare i successivi.",
                validPop3Id,
                "ordine_sintetico_001.pdf",
                "application/pdf",
                pdfBytes);

        EmailIngestionProperties pop3Props = new EmailIngestionProperties(
                true,
                "pop3",
                "127.0.0.1",
                greenMail.getPop3().getPort(),
                pop3UserLogin,
                MAIL_AUTH,
                "INBOX",
                Duration.ofSeconds(1),
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                10 * 1024 * 1024,
                List.of("application/pdf"));
        EmailIngestionService pop3Service = new EmailIngestionService(
                new JakartaEmailMailboxClient(pop3Props, new MimeEmailParser(pop3Props, Clock.systemUTC())),
                customerDirectoryClient,
                requestService);

        assertThat(pop3Service.pollMailbox()).isEqualTo(1);
        assertThat(pop3Service.pollMailbox()).isEqualTo(0);

        Request savedPop3 = findByMessageId(validPop3Id).orElseThrow();
        assertThat(savedPop3.status()).isEqualTo(RequestStatus.RECEIVED);
        assertThat(savedPop3.customerId()).isEqualTo("CLI-001");
        assertThat(findByMessageId(malformedPop3Id)).isEmpty();
        assertThat(eventCollector.receivedIds().stream().filter(savedPop3.id()::equals).count()).isEqualTo(1);
    }

    private static MimeMessage buildMalformedFromMessage(String messageId) throws Exception {
        MimeMessage malformed = new MimeMessage(Session.getInstance(new Properties()));
        malformed.setHeader("From", "mittente malformato <@@>");
        malformed.setSubject("Messaggio con From malformato", "UTF-8");
        malformed.setText("Corpo non elaborabile per header From invalido.", "UTF-8");
        malformed.saveChanges();
        malformed.setHeader("Message-ID", messageId);
        return malformed;
    }

    private Optional<Request> findByMessageId(String messageId) {
        return requestService.findAll().stream()
                .filter(request -> messageId.equals(request.externalMessageId()))
                .findFirst();
    }

    private static void sendEmailWithAttachment(
            String from,
            String subject,
            String body,
            String messageId,
            String fileName,
            String contentType,
            byte[] attachmentBytes) throws Exception {
        sendEmailWithAttachmentTo(from, MAILBOX_ADDRESS, subject, body, messageId, fileName, contentType, attachmentBytes);
    }

    private static void sendEmailWithAttachmentTo(
            String from,
            String to,
            String subject,
            String body,
            String messageId,
            String fileName,
            String contentType,
            byte[] attachmentBytes) throws Exception {
        Properties smtpProps = new Properties();
        smtpProps.put("mail.smtp.host", "127.0.0.1");
        smtpProps.put("mail.smtp.port", String.valueOf(greenMail.getSmtp().getPort()));
        Session smtpSession = Session.getInstance(smtpProps);

        MimeMessage message = new MimeMessage(smtpSession) {
            @Override
            protected void updateMessageID() throws MessagingException {
                setHeader("Message-ID", messageId);
            }
        };
        message.setFrom(new InternetAddress(from));
        message.setRecipient(Message.RecipientType.TO, new InternetAddress(to));
        message.setSubject(subject, "UTF-8");

        MimeMultipart multipart = new MimeMultipart("mixed");
        MimeBodyPart textPart = new MimeBodyPart();
        textPart.setText(body, "UTF-8");
        multipart.addBodyPart(textPart);

        MimeBodyPart attachmentPart = new MimeBodyPart();
        attachmentPart.setDataHandler(new DataHandler(new ByteArrayDataSource(attachmentBytes, contentType)));
        attachmentPart.setFileName(fileName);
        multipart.addBodyPart(attachmentPart);

        message.setContent(multipart);
        message.saveChanges();
        message.setHeader("Message-ID", messageId);

        Transport.send(message);
    }

    private static void awaitUntil(Duration timeout, BooleanSupplier condition) throws InterruptedException {
        Instant deadline = Instant.now().plus(timeout);
        while (Instant.now().isBefore(deadline)) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(50);
        }
        assertThat(condition.getAsBoolean())
                .as("Condizione non soddisfatta entro " + timeout)
                .isTrue();
    }

    @TestConfiguration
    static class CoreStubConfig {

        @Bean
        @Primary
        InMemoryRequestService inMemoryRequestService(ApplicationEventPublisher publisher) {
            return new InMemoryRequestService(publisher);
        }

        @Bean
        ReceivedEventCollector receivedEventCollector() {
            return new ReceivedEventCollector();
        }
    }

    static class ReceivedEventCollector {

        private final List<UUID> receivedIds = new CopyOnWriteArrayList<>();

        @EventListener
        void on(RequestReceived event) {
            receivedIds.add(event.requestId());
        }

        List<UUID> receivedIds() {
            return List.copyOf(receivedIds);
        }

        void clear() {
            receivedIds.clear();
        }
    }

    /**
     * Stub in-memory del contratto {@link RequestService} usato fino al merge dell'implementazione
     * PostgreSQL (#2): rispetta deduplicazione, persistenza allegati, stati ed eventi Spring.
     */
    static class InMemoryRequestService implements RequestService {

        private final ApplicationEventPublisher publisher;
        private final Path attachmentRoot;
        private final Map<UUID, Request> requests = new ConcurrentHashMap<>();
        private final Map<String, UUID> dedupIndex = new ConcurrentHashMap<>();
        private final Map<UUID, List<RequestLogEntry>> logs = new ConcurrentHashMap<>();

        InMemoryRequestService(ApplicationEventPublisher publisher) {
            this.publisher = publisher;
            try {
                this.attachmentRoot = Files.createTempDirectory("poc-ingestion-it-");
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        void clear() {
            requests.clear();
            dedupIndex.clear();
            logs.clear();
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
            logs.put(candidateId, new CopyOnWriteArrayList<>(
                    List.of(new RequestLogEntry(Instant.now(), null, RequestStatus.RECEIVED, null))));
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
            List<RequestLogEntry> entries = logs.get(requestId);
            if (entries == null) {
                throw new RequestNotFoundException(requestId);
            }
            return List.copyOf(entries);
        }

        @Override
        public void markExtracted(UUID requestId, String extractedText) {
            throw new UnsupportedOperationException("Non usato nei test di acquisizione");
        }

        @Override
        public void markInterpreted(UUID requestId, String interpretationJson) {
            throw new UnsupportedOperationException("Non usato nei test di acquisizione");
        }

        @Override
        public void markValidated(UUID requestId, Outcome outcome) {
            throw new UnsupportedOperationException("Non usato nei test di acquisizione");
        }

        @Override
        public void markNeedsReview(UUID requestId, Outcome outcome) {
            throw new UnsupportedOperationException("Non usato nei test di acquisizione");
        }

        @Override
        public void markForwarded(UUID requestId) {
            throw new UnsupportedOperationException("Non usato nei test di acquisizione");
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
            logs.get(requestId).add(new RequestLogEntry(Instant.now(), current.status(), RequestStatus.FAILED, reason));
        }

        @Override
        public void markForwardingFailed(UUID requestId, String reason) {
            throw new UnsupportedOperationException("Non usato nei test di acquisizione");
        }

        @Override
        public boolean retryForwarding(UUID requestId, int maxAttempts) {
            throw new UnsupportedOperationException("Non usato nei test di acquisizione");
        }

        private List<Attachment> saveAttachments(UUID requestId, List<NewAttachment> incoming) {
            List<Attachment> saved = new ArrayList<>();
            for (int i = 0; i < incoming.size(); i++) {
                NewAttachment att = incoming.get(i);
                Path file = attachmentRoot.resolve(requestId + "-" + i + "-" + att.fileName());
                try {
                    Files.write(file, att.content());
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                saved.add(new Attachment(att.fileName(), att.contentType(), file));
            }
            return List.copyOf(saved);
        }
    }
}
