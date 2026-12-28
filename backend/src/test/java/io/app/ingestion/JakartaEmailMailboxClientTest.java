package io.app.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.mail.Flags;
import jakarta.mail.Folder;
import jakarta.mail.FolderClosedException;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.Store;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * Test di unità per {@link JakartaEmailMailboxClient}: isolamento degli errori per singolo
 * messaggio, propagazione degli errori di connessione e fallback in sola lettura.
 */
@ExtendWith(OutputCaptureExtension.class)
class JakartaEmailMailboxClientTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-27T11:00:00Z");

    private EmailIngestionProperties imapProperties;
    private MimeEmailParser parser;
    private Session session;

    @BeforeEach
    void setUp() {
        imapProperties = new EmailIngestionProperties(
                true,
                "imap",
                "localhost",
                3143,
                "aira",
                "test_mail_auth",
                "INBOX",
                Duration.ofSeconds(1),
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                10 * 1024 * 1024,
                List.of("application/pdf"));
        parser = new MimeEmailParser(imapProperties, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
        session = Session.getInstance(new Properties());
    }

    @Test
    void skipsMalformedFromEmailLogsWarningAndProcessesSubsequentValidEmails(CapturedOutput output) throws Exception {
        MimeMessage malformed = new MimeMessage(session);
        malformed.setHeader("From", "mittente non valido <@@>");
        malformed.setSubject("Email malformata", "UTF-8");
        malformed.setText("Corpo malformato", "UTF-8");
        malformed.saveChanges();
        malformed.setHeader("Message-ID", "<bad-from-001@cliente.example.com>");

        assertThatThrownBy(malformed::getFrom).isInstanceOf(AddressException.class);

        MimeMessage valid = validMimeMessage("<valid-002@cliente-c001.example.com>", "Ordine valido");

        Store store = mock(Store.class);
        Folder folder = mock(Folder.class);
        when(store.getFolder("INBOX")).thenReturn(folder);
        when(store.isConnected()).thenReturn(true);
        when(folder.isOpen()).thenReturn(true);
        when(folder.search(any())).thenReturn(new Message[] {malformed, valid});

        JakartaEmailMailboxClient client = clientWithStore(imapProperties, store);
        List<IncomingEmail> acquired = new ArrayList<>();

        client.poll(acquired::add);

        assertThat(acquired).hasSize(1);
        assertThat(acquired.getFirst().messageId()).isEqualTo("<valid-002@cliente-c001.example.com>");
        assertThat(acquired.getFirst().sender()).isEqualTo("ordini@cliente-c001.example.com");
        assertThat(malformed.isSet(Flags.Flag.SEEN)).isFalse();
        assertThat(valid.isSet(Flags.Flag.SEEN)).isTrue();
        assertThat(output.getOut()).contains("<bad-from-001@cliente.example.com>", "AddressException");
    }

    @Test
    void propagatesMailboxAccessExceptionWhenFolderClosesMidPoll() throws Exception {
        Store store = mock(Store.class);
        Folder folder = mock(Folder.class);
        MimeMessage failingMessage = mock(MimeMessage.class);

        when(store.getFolder("INBOX")).thenReturn(folder);
        when(store.isConnected()).thenReturn(true);
        when(folder.isOpen()).thenReturn(true);
        when(folder.search(any())).thenReturn(new Message[] {failingMessage});
        when(failingMessage.getFrom()).thenThrow(new FolderClosedException(folder, "Connessione persa"));

        JakartaEmailMailboxClient client = clientWithStore(imapProperties, store);
        List<IncomingEmail> acquired = new ArrayList<>();

        assertThatThrownBy(() -> client.poll(acquired::add))
                .isInstanceOf(MailboxAccessException.class)
                .hasCauseInstanceOf(FolderClosedException.class);
        assertThat(acquired).isEmpty();
    }

    @Test
    void fallsBackToReadOnlyWhenImapReadWriteOpenIsRejected() throws Exception {
        MimeMessage valid = validMimeMessage("<readonly-001@cliente-c001.example.com>", "Ordine read-only");

        Store store = mock(Store.class);
        Folder folder = mock(Folder.class);
        when(store.getFolder("INBOX")).thenReturn(folder);
        when(store.isConnected()).thenReturn(true);
        when(folder.isOpen()).thenReturn(true);
        doThrow(new MessagingException("READ_WRITE non consentito")).when(folder).open(Folder.READ_WRITE);
        doNothing().when(folder).open(Folder.READ_ONLY);
        when(folder.search(any())).thenReturn(new Message[] {valid});

        JakartaEmailMailboxClient client = clientWithStore(imapProperties, store);
        List<IncomingEmail> acquired = new ArrayList<>();

        client.poll(acquired::add);

        verify(folder).open(Folder.READ_ONLY);
        assertThat(acquired).hasSize(1);
        assertThat(acquired.getFirst().messageId()).isEqualTo("<readonly-001@cliente-c001.example.com>");
        assertThat(valid.isSet(Flags.Flag.SEEN)).isFalse();
    }

    private JakartaEmailMailboxClient clientWithStore(EmailIngestionProperties props, Store store) {
        return new JakartaEmailMailboxClient(props, parser) {
            @Override
            Store openStore(Session s) {
                return store;
            }
        };
    }

    private MimeMessage validMimeMessage(String messageId, String subject) throws Exception {
        MimeMessage message = new MimeMessage(session);
        message.setFrom(new InternetAddress("ordini@cliente-c001.example.com"));
        message.setSubject(subject, "UTF-8");
        message.setText("Ordine valido dopo errore", "UTF-8");
        message.saveChanges();
        message.setHeader("Message-ID", messageId);
        return message;
    }
}
