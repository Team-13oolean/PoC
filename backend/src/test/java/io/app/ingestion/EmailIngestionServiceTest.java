package io.app.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.app.core.Channel;
import io.app.core.NewRequest;
import io.app.core.RequestService;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * Test di unità del servizio di acquisizione e-mail (copertura TU-8, TU-9, TU-10 e TU-11).
 */
@ExtendWith(OutputCaptureExtension.class)
class EmailIngestionServiceTest {

    private static final Instant FIXED_TIME = Instant.parse("2026-12-26T10:15:30Z");
    private static final byte[] PDF_BYTES = "%PDF-1.4\nordine sintetico\n%%EOF".getBytes(StandardCharsets.UTF_8);

    private EmailMailboxClient mailboxClient;
    private CustomerDirectoryClient customerDirectory;
    private RequestService requestService;
    private EmailIngestionService service;

    @BeforeEach
    void setUp() {
        mailboxClient = mock(EmailMailboxClient.class);
        customerDirectory = mock(CustomerDirectoryClient.class);
        requestService = mock(RequestService.class);
        service = new EmailIngestionService(mailboxClient, customerDirectory, requestService);
    }

    @Test
    void tu8_acquiresEmailWithPdfAttachmentInReceivedState(CapturedOutput output) {
        UUID generatedId = UUID.randomUUID();
        when(customerDirectory.findCustomerIdByEmail("ordini@cliente-c001.example.com"))
                .thenReturn(Optional.of("CLI-001"));
        when(requestService.register(any(NewRequest.class))).thenReturn(Optional.of(generatedId));

        IncomingEmail email = new IncomingEmail(
                "<msg-001@cliente-c001.example.com>",
                "ordini@cliente-c001.example.com",
                "Ordine urgente materiale",
                "In allegato l'ordine PDF per il reparto assemblaggio.",
                FIXED_TIME,
                List.of(new IncomingAttachment("ordine_sintetico_001.pdf", "application/pdf", PDF_BYTES)),
                List.of());

        Optional<UUID> result = service.ingestEmail(email);

        assertThat(result).contains(generatedId);
        ArgumentCaptor<NewRequest> captor = ArgumentCaptor.forClass(NewRequest.class);
        verify(requestService).register(captor.capture());
        verify(requestService, never()).markFailed(any(), any());

        NewRequest saved = captor.getValue();
        assertThat(saved.channel()).isEqualTo(Channel.EMAIL);
        assertThat(saved.externalMessageId()).isEqualTo("<msg-001@cliente-c001.example.com>");
        assertThat(saved.sender()).isEqualTo("ordini@cliente-c001.example.com");
        assertThat(saved.customerId()).isEqualTo("CLI-001");
        assertThat(saved.receivedAt()).isEqualTo(FIXED_TIME);
        assertThat(saved.content()).contains("Oggetto: Ordine urgente materiale");
        assertThat(saved.content()).contains("In allegato l'ordine PDF per il reparto assemblaggio.");
        assertThat(saved.attachments()).hasSize(1);
        assertThat(saved.attachments().getFirst().fileName()).isEqualTo("ordine_sintetico_001.pdf");
        assertThat(saved.attachments().getFirst().contentType()).isEqualTo("application/pdf");
        assertThat(saved.attachments().getFirst().content()).isEqualTo(PDF_BYTES);
        assertThat(output.getOut()).contains("RECEIVED", "<msg-001@cliente-c001.example.com>");
    }

    @Test
    void tu8_registersRequestWithNullCustomerIdWhenSenderNotInDirectory() {
        UUID generatedId = UUID.randomUUID();
        when(customerDirectory.findCustomerIdByEmail("sconosciuto@esterno.example.com"))
                .thenReturn(Optional.empty());
        when(requestService.register(any(NewRequest.class))).thenReturn(Optional.of(generatedId));

        IncomingEmail email = new IncomingEmail(
                "<msg-unknown@esterno.example.com>",
                "sconosciuto@esterno.example.com",
                "Richiesta ordine",
                "Testo richiesta",
                FIXED_TIME,
                List.of(new IncomingAttachment("ordine.pdf", "application/pdf", PDF_BYTES)),
                List.of());

        Optional<UUID> result = service.ingestEmail(email);

        assertThat(result).contains(generatedId);
        ArgumentCaptor<NewRequest> captor = ArgumentCaptor.forClass(NewRequest.class);
        verify(requestService).register(captor.capture());
        assertThat(captor.getValue().customerId()).isNull();
    }

    @Test
    void tu9_discardsDuplicateAlreadyPresentInCoreAndLogsEvent(CapturedOutput output) {
        when(customerDirectory.findCustomerIdByEmail("ordini@cliente-c001.example.com"))
                .thenReturn(Optional.of("CLI-001"));
        when(requestService.register(any(NewRequest.class))).thenReturn(Optional.empty());

        IncomingEmail email = new IncomingEmail(
                "<msg-dup-core@cliente-c001.example.com>",
                "ordini@cliente-c001.example.com",
                "Ordine duplicato",
                "Corpo duplicato",
                FIXED_TIME,
                List.of(new IncomingAttachment("ordine.pdf", "application/pdf", PDF_BYTES)),
                List.of());

        Optional<UUID> result = service.ingestEmail(email);

        assertThat(result).isEmpty();
        verify(requestService, never()).markFailed(any(), any());
        assertThat(output.getOut()).contains("duplicata", "<msg-dup-core@cliente-c001.example.com>");
    }

    @Test
    void tu9_discardsDuplicateSeenInSameSessionWithoutRequeryingCore(CapturedOutput output) {
        UUID generatedId = UUID.randomUUID();
        when(customerDirectory.findCustomerIdByEmail("ordini@cliente-c001.example.com"))
                .thenReturn(Optional.of("CLI-001"));
        when(requestService.register(any(NewRequest.class))).thenReturn(Optional.of(generatedId));

        IncomingEmail email = new IncomingEmail(
                "<msg-dup-session@cliente-c001.example.com>",
                "ordini@cliente-c001.example.com",
                "Ordine ripetuto",
                "Testo ordine",
                FIXED_TIME,
                List.of(new IncomingAttachment("ordine.pdf", "application/pdf", PDF_BYTES)),
                List.of());

        assertThat(service.ingestEmail(email)).contains(generatedId);
        assertThat(service.ingestEmail(email)).isEmpty();

        verify(requestService, times(1)).register(any(NewRequest.class));
        verify(customerDirectory, times(1)).findCustomerIdByEmail("ordini@cliente-c001.example.com");
        assertThat(output.getOut()).contains("duplicata", "<msg-dup-session@cliente-c001.example.com>");
    }

    @Test
    void tu10_marksRequestAsFailedWhenAttachmentIsUnsupportedOrUnreadable(CapturedOutput output) {
        UUID generatedId = UUID.randomUUID();
        when(customerDirectory.findCustomerIdByEmail("ordini@cliente-c001.example.com"))
                .thenReturn(Optional.of("CLI-001"));
        when(requestService.register(any(NewRequest.class))).thenReturn(Optional.of(generatedId));

        IncomingEmail email = new IncomingEmail(
                "<msg-bad-att@cliente-c001.example.com>",
                "ordini@cliente-c001.example.com",
                "Ordine con archivio non ammesso",
                "Vedi allegato.",
                FIXED_TIME,
                List.of(),
                List.of(new AttachmentError(
                        "archivio.zip",
                        "application/zip",
                        "Formato allegato non supportato (application/zip): archivio.zip")));

        Optional<UUID> result = service.ingestEmail(email);

        assertThat(result).contains(generatedId);
        ArgumentCaptor<NewRequest> captor = ArgumentCaptor.forClass(NewRequest.class);
        verify(requestService).register(captor.capture());
        assertThat(captor.getValue().attachments()).isEmpty();
        verify(requestService).markFailed(
                generatedId,
                "Formato allegato non supportato (application/zip): archivio.zip");
        assertThat(output.getOut()).contains("FAILED", "archivio.zip");
    }

    @Test
    @SuppressWarnings("unchecked")
    void tu11_logsMailboxAccessErrorAndResumesOnNextCycleWithoutLosingRequests(CapturedOutput output) {
        UUID id1 = UUID.randomUUID();
        UUID id2 = UUID.randomUUID();
        when(customerDirectory.findCustomerIdByEmail("ordini@cliente-c001.example.com"))
                .thenReturn(Optional.of("CLI-001"));
        when(requestService.register(any(NewRequest.class)))
                .thenReturn(Optional.of(id1))
                .thenReturn(Optional.of(id2));

        IncomingEmail firstEmail = new IncomingEmail(
                "<msg-cycle-1@cliente-c001.example.com>",
                "ordini@cliente-c001.example.com",
                "Ordine 1",
                "Prima e-mail",
                FIXED_TIME,
                List.of(new IncomingAttachment("ordine1.pdf", "application/pdf", PDF_BYTES)),
                List.of());
        IncomingEmail secondEmail = new IncomingEmail(
                "<msg-cycle-2@cliente-c001.example.com>",
                "ordini@cliente-c001.example.com",
                "Ordine 2",
                "Seconda e-mail dopo ripristino",
                FIXED_TIME.plusSeconds(60),
                List.of(new IncomingAttachment("ordine2.pdf", "application/pdf", PDF_BYTES)),
                List.of());

        doAnswer(invocation -> {
            Consumer<IncomingEmail> consumer = invocation.getArgument(0);
            consumer.accept(firstEmail);
            throw new MailboxAccessException("Connessione interrotta dal server IMAP", new RuntimeException("timeout"));
        }).doAnswer(invocation -> {
            Consumer<IncomingEmail> consumer = invocation.getArgument(0);
            consumer.accept(secondEmail);
            return null;
        }).when(mailboxClient).poll(any());

        int firstCycleCount = service.pollMailbox();
        int secondCycleCount = service.pollMailbox();

        assertThat(firstCycleCount).isEqualTo(1);
        assertThat(secondCycleCount).isEqualTo(1);
        verify(requestService, times(2)).register(any(NewRequest.class));
        assertThat(output.getOut()).contains("Errore di accesso alla casella e-mail");
    }

    @Test
    @SuppressWarnings("unchecked")
    void schedulerSkipsPollingWhenRequestServiceIsUnavailableAndDelegatesOnceAvailable() {
        ObjectProvider<RequestService> emptyProvider = mock(ObjectProvider.class);
        when(emptyProvider.getIfAvailable()).thenReturn(null);

        EmailPollingScheduler waitingScheduler = new EmailPollingScheduler(
                mailboxClient, customerDirectory, emptyProvider);
        waitingScheduler.poll();
        verify(mailboxClient, never()).poll(any());

        EmailPollingScheduler directScheduler = new EmailPollingScheduler(service);
        directScheduler.poll();
        verify(mailboxClient, times(1)).poll(any());
    }
}
