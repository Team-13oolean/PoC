package io.app.ingestion;

import jakarta.mail.Flags;
import jakarta.mail.Folder;
import jakarta.mail.FolderClosedException;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.Store;
import jakarta.mail.StoreClosedException;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.search.FlagTerm;
import java.util.Objects;
import java.util.Properties;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Implementazione basata su Jakarta Mail (Eclipse Angus Mail) compatibile con IMAP/IMAPS
 * e POP3/POP3S tramite configurazione esterna.
 */
public class JakartaEmailMailboxClient implements EmailMailboxClient {

    private static final Logger log = LoggerFactory.getLogger(JakartaEmailMailboxClient.class);

    private final EmailIngestionProperties properties;
    private final MimeEmailParser parser;

    public JakartaEmailMailboxClient(EmailIngestionProperties properties, MimeEmailParser parser) {
        this.properties = Objects.requireNonNull(properties, "properties");
        this.parser = Objects.requireNonNull(parser, "parser");
    }

    @Override
    public void poll(Consumer<IncomingEmail> consumer) {
        Objects.requireNonNull(consumer, "consumer");
        Session session = Session.getInstance(buildMailProperties());
        Store store = null;
        Folder folder = null;
        try {
            store = openStore(session);
            store.connect(
                    properties.host(),
                    properties.port(),
                    properties.username(),
                    properties.password());

            folder = store.getFolder(properties.folder());
            boolean writable = openFolder(folder);
            Message[] messages = fetchMessages(folder);

            for (Message message : messages) {
                if (!(message instanceof MimeMessage mimeMessage)) {
                    continue;
                }
                try {
                    IncomingEmail email = parser.parse(mimeMessage);
                    consumer.accept(email);
                    if (properties.isImap() && writable) {
                        message.setFlag(Flags.Flag.SEEN, true);
                    }
                } catch (FolderClosedException | StoreClosedException e) {
                    throw e;
                } catch (MessagingException | RuntimeException e) {
                    log.warn(
                            "Errore durante l'elaborazione del messaggio e-mail #{} (messageId={}): "
                                    + "passaggio al messaggio successivo",
                            message.getMessageNumber(),
                            safeMessageId(mimeMessage),
                            e);
                }
            }
        } catch (MessagingException e) {
            throw new MailboxAccessException(
                    "Impossibile accedere alla casella "
                            + properties.protocol() + "://" + properties.host() + ":" + properties.port()
                            + "/" + properties.folder(),
                    e);
        } finally {
            closeQuietly(folder);
            closeQuietly(store);
        }
    }

    Store openStore(Session session) throws MessagingException {
        return session.getStore(properties.protocol());
    }

    private Properties buildMailProperties() {
        String proto = properties.protocol();
        String connectMs = String.valueOf(properties.connectTimeout().toMillis());
        String readMs = String.valueOf(properties.readTimeout().toMillis());

        Properties mailProps = new Properties();
        mailProps.put("mail.store.protocol", proto);
        mailProps.put("mail." + proto + ".host", properties.host());
        mailProps.put("mail." + proto + ".port", String.valueOf(properties.port()));
        mailProps.put("mail." + proto + ".connectiontimeout", connectMs);
        mailProps.put("mail." + proto + ".timeout", readMs);
        mailProps.put("mail." + proto + ".writetimeout", readMs);
        if (properties.isSsl()) {
            mailProps.put("mail." + proto + ".ssl.enable", "true");
        }
        return mailProps;
    }

    private boolean openFolder(Folder folder) throws MessagingException {
        if (properties.isImap()) {
            try {
                folder.open(Folder.READ_WRITE);
                return true;
            } catch (MessagingException e) {
                log.debug("Apertura in READ_WRITE non consentita su {}, ripiego su READ_ONLY: {}",
                        properties.folder(), e.getMessage());
                folder.open(Folder.READ_ONLY);
                return false;
            }
        }
        // In POP3 si apre in sola lettura per non cancellare i messaggi dalla casella locale (es. Mailpit)
        folder.open(Folder.READ_ONLY);
        return false;
    }

    private Message[] fetchMessages(Folder folder) throws MessagingException {
        if (properties.isImap()) {
            return folder.search(new FlagTerm(new Flags(Flags.Flag.SEEN), false));
        }
        return folder.getMessages();
    }

    private static String safeMessageId(MimeMessage message) {
        try {
            String id = message.getMessageID();
            return (id != null && !id.isBlank()) ? id.strip() : "n/d";
        } catch (MessagingException ignored) {
            return "n/d";
        }
    }

    private static void closeQuietly(Folder folder) {
        if (folder != null && folder.isOpen()) {
            try {
                folder.close(false);
            } catch (MessagingException e) {
                log.debug("Errore durante la chiusura della cartella e-mail: {}", e.getMessage());
            }
        }
    }

    private static void closeQuietly(Store store) {
        if (store != null && store.isConnected()) {
            try {
                store.close();
            } catch (MessagingException e) {
                log.debug("Errore durante la chiusura della connessione alla casella e-mail: {}",
                        e.getMessage());
            }
        }
    }
}
