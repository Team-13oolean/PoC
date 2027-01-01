package io.app.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.activation.DataHandler;
import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import jakarta.mail.util.ByteArrayDataSource;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Test di unità per il parsing MIME, la validazione degli allegati e il mapping verso il core.
 */
class MimeEmailParserTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-26T12:00:00Z");
    private static final byte[] SAMPLE_PDF = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\n%%EOF".getBytes(StandardCharsets.UTF_8);

    private EmailIngestionProperties properties;
    private MimeEmailParser parser;
    private Session session;

    @BeforeEach
    void setUp() {
        properties = new EmailIngestionProperties(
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
                1024,
                List.of("application/pdf"));
        parser = new MimeEmailParser(properties, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
        session = Session.getInstance(new Properties());
    }

    @Test
    void parsesMultipartMixedEmailWithPdfAttachment() throws Exception {
        MimeMessage message = new MimeMessage(session);
        message.setFrom(new InternetAddress("Cliente C001 <ordini@cliente-c001.example.com>"));
        message.setRecipient(Message.RecipientType.TO, new InternetAddress("aira@azienda.example.com"));
        message.setSubject("Ordine pannelli", "UTF-8");
        message.setSentDate(Date.from(FIXED_NOW.minusSeconds(30)));
        message.setHeader("Message-ID", "<order-101@cliente-c001.example.com>");

        MimeMultipart mixed = new MimeMultipart("mixed");

        MimeBodyPart textPart = new MimeBodyPart();
        textPart.setText("Buongiorno, alleghiamo l'ordine di oggi.", "UTF-8");
        mixed.addBodyPart(textPart);

        MimeBodyPart pdfPart = new MimeBodyPart();
        pdfPart.setDataHandler(new DataHandler(new ByteArrayDataSource(SAMPLE_PDF, "application/pdf")));
        pdfPart.setFileName("ordine_sintetico_001.pdf");
        mixed.addBodyPart(pdfPart);

        message.setContent(mixed);
        message.saveChanges();
        message.setHeader("Message-ID", "<order-101@cliente-c001.example.com>");

        IncomingEmail parsed = parser.parse(message);

        assertThat(parsed.messageId()).isEqualTo("<order-101@cliente-c001.example.com>");
        assertThat(parsed.sender()).isEqualTo("ordini@cliente-c001.example.com");
        assertThat(parsed.subject()).isEqualTo("Ordine pannelli");
        assertThat(parsed.bodyText()).isEqualTo("Buongiorno, alleghiamo l'ordine di oggi.");
        assertThat(parsed.receivedAt()).isEqualTo(FIXED_NOW.minusSeconds(30));
        assertThat(parsed.attachmentErrors()).isEmpty();
        assertThat(parsed.attachments()).hasSize(1);
        assertThat(parsed.attachments().getFirst().fileName()).isEqualTo("ordine_sintetico_001.pdf");
        assertThat(parsed.attachments().getFirst().contentType()).isEqualTo("application/pdf");
        assertThat(parsed.attachments().getFirst().content()).isEqualTo(SAMPLE_PDF);
    }

    @Test
    void infersPdfMimeTypeWhenSentAsOctetStreamWithPdfExtension() throws Exception {
        MimeMessage message = new MimeMessage(session);
        message.setFrom(new InternetAddress("ordini@cliente-c001.example.com"));
        message.setSubject("Ordine octet-stream", "UTF-8");

        MimeMultipart mixed = new MimeMultipart("mixed");
        MimeBodyPart pdfPart = new MimeBodyPart();
        pdfPart.setDataHandler(new DataHandler(new ByteArrayDataSource(SAMPLE_PDF, "application/octet-stream")));
        pdfPart.setFileName("ORDINE_URGENTE.PDF");
        mixed.addBodyPart(pdfPart);
        message.setContent(mixed);
        message.saveChanges();

        IncomingEmail parsed = parser.parse(message);

        assertThat(parsed.attachmentErrors()).isEmpty();
        assertThat(parsed.attachments()).hasSize(1);
        assertThat(parsed.attachments().getFirst().contentType()).isEqualTo("application/pdf");
        assertThat(parsed.attachments().getFirst().fileName()).isEqualTo("ORDINE_URGENTE.PDF");
    }

    @Test
    void prefersPlainTextInMultipartAlternativeAndFallsBackToStrippedHtml() throws Exception {
        MimeMessage alternativeMsg = new MimeMessage(session);
        alternativeMsg.setFrom(new InternetAddress("ordini@cliente-c001.example.com"));
        alternativeMsg.setSubject("Alternativo", "UTF-8");

        MimeMultipart alt = new MimeMultipart("alternative");
        MimeBodyPart plain = new MimeBodyPart();
        plain.setText("Testo semplice preferito", "UTF-8");
        MimeBodyPart html = new MimeBodyPart();
        html.setContent("<p>Testo <b>HTML</b> secondario</p>", "text/html; charset=UTF-8");
        alt.addBodyPart(plain);
        alt.addBodyPart(html);
        alternativeMsg.setContent(alt);
        alternativeMsg.saveChanges();

        assertThat(parser.parse(alternativeMsg).bodyText()).isEqualTo("Testo semplice preferito");

        MimeMessage htmlOnly = new MimeMessage(session);
        htmlOnly.setFrom(new InternetAddress("ordini@cliente-c001.example.com"));
        htmlOnly.setSubject("Solo HTML", "UTF-8");
        htmlOnly.setContent("<p>Riga 1<br/>Riga <b>2</b></p>", "text/html; charset=UTF-8");
        htmlOnly.saveChanges();

        assertThat(parser.parse(htmlOnly).bodyText()).isEqualTo("Riga 1\nRiga 2");
    }

    @Test
    void reportsAttachmentErrorsForUnsupportedEmptyAndOversizedFiles() throws Exception {
        MimeMessage message = new MimeMessage(session);
        message.setFrom(new InternetAddress("ordini@cliente-c001.example.com"));
        message.setSubject("Allegati non validi", "UTF-8");

        MimeMultipart mixed = new MimeMultipart("mixed");

        MimeBodyPart zipPart = new MimeBodyPart();
        zipPart.setDataHandler(new DataHandler(new ByteArrayDataSource(new byte[] {1, 2, 3}, "application/zip")));
        zipPart.setFileName("archivio.zip");
        mixed.addBodyPart(zipPart);

        MimeBodyPart emptyPdf = new MimeBodyPart();
        emptyPdf.setDataHandler(new DataHandler(new ByteArrayDataSource(new byte[0], "application/pdf")));
        emptyPdf.setFileName("vuoto.pdf");
        mixed.addBodyPart(emptyPdf);

        MimeBodyPart bigPdf = new MimeBodyPart();
        bigPdf.setDataHandler(new DataHandler(new ByteArrayDataSource(new byte[2048], "application/pdf")));
        bigPdf.setFileName("grande.pdf");
        mixed.addBodyPart(bigPdf);

        message.setContent(mixed);
        message.saveChanges();

        IncomingEmail parsed = parser.parse(message);

        assertThat(parsed.attachments()).isEmpty();
        assertThat(parsed.attachmentErrors()).hasSize(3);
        assertThat(parsed.attachmentErrors())
                .extracting(AttachmentError::fileName)
                .containsExactly("archivio.zip", "vuoto.pdf", "grande.pdf");
    }

    @Test
    void generatesDeterministicSyntheticMessageIdWhenHeaderIsMissing() throws Exception {
        MimeMessage message = new MimeMessage(session);
        message.setFrom(new InternetAddress("ordini@cliente-c001.example.com"));
        message.setSubject("Senza Message-ID", "UTF-8");
        message.setSentDate(Date.from(FIXED_NOW));
        message.setText("Testo semplice", "UTF-8");
        message.saveChanges();
        message.removeHeader("Message-ID");

        IncomingEmail first = parser.parse(message);
        IncomingEmail second = parser.parse(message);

        assertThat(first.messageId()).startsWith("<synthetic-sha256-").endsWith(">");
        assertThat(first.messageId()).isEqualTo(second.messageId());
    }

    @Test
    void composesRequestContentFromSubjectAndBody() {
        assertThat(EmailRequestMapper.composeContent("Ordine #1", "25 pannelli"))
                .isEqualTo("Oggetto: Ordine #1\n\n25 pannelli");
        assertThat(EmailRequestMapper.composeContent("Solo oggetto", "   "))
                .isEqualTo("Oggetto: Solo oggetto");
        assertThat(EmailRequestMapper.composeContent("   ", "Solo testo"))
                .isEqualTo("Solo testo");
        assertThat(EmailRequestMapper.composeContent(null, null)).isEmpty();
    }

    @Test
    void detectsProtocolFlagsAndExtensionFallbacks() {
        EmailIngestionProperties imaps = new EmailIngestionProperties(
                true, "IMAPS", "mail.example.com", 993, "u", "auth_val", "INBOX",
                Duration.ofSeconds(1), Duration.ofSeconds(5), Duration.ofSeconds(5),
                Duration.ofSeconds(5), 1024, List.of("application/pdf", "image/png", "image/jpeg", "image/tiff"));

        assertThat(imaps.isImap()).isTrue();
        assertThat(imaps.isSsl()).isTrue();
        assertThat(imaps.isContentTypeAllowed("application/octet-stream", "scan.png")).isTrue();
        assertThat(imaps.isContentTypeAllowed("application/octet-stream", "foto.jpeg")).isTrue();
        assertThat(imaps.isContentTypeAllowed("application/octet-stream", "doc.tiff")).isTrue();
        assertThat(imaps.isContentTypeAllowed("application/zip", "archivio.zip")).isFalse();
    }
}
