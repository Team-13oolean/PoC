package io.app.core;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Query sulle tabelle del nucleo comune (create da {@code db/migration}). Non decide nulla: regole,
 * transazioni ed eventi stanno in {@link RequestServiceImpl}, l'unica classe che la usa.
 */
@Repository
class RequestRepository {

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    RequestRepository(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** @return falso, senza inserire nulla, se il messaggio era già registrato */
    boolean insert(UUID id, NewRequest request, RequestStatus status) {
        int inserted = jdbc.sql("""
                INSERT INTO requests (id, channel, external_message_id, sender, customer_id,
                                      received_at, content, status)
                VALUES (:id, :channel, :messageId, :sender, :customerId,
                        :receivedAt, :content, :status)
                ON CONFLICT (channel, external_message_id) DO NOTHING
                """)
                .param("id", id)
                .param("channel", request.channel().name())
                .param("messageId", clean(request.externalMessageId()))
                .param("sender", clean(request.sender()))
                .param("customerId", clean(request.customerId()))
                .param("receivedAt", toColumn(request.receivedAt()))
                .param("content", clean(request.content()))
                .param("status", status.name())
                .update();
        return inserted == 1;
    }

    void insertAttachments(UUID requestId, List<Attachment> attachments) {
        int position = 1;
        for (Attachment attachment : attachments) {
            jdbc.sql("""
                    INSERT INTO attachments (request_id, position, file_name, content_type, path)
                    VALUES (:requestId, :position, :fileName, :contentType, :path)
                    """)
                    .param("requestId", requestId)
                    .param("position", position++)
                    .param("fileName", clean(attachment.fileName()))
                    .param("contentType", clean(attachment.contentType()))
                    .param("path", attachment.path().toString())
                    .update();
        }
    }

    Optional<Request> find(UUID id) {
        return jdbc.sql("SELECT * FROM requests WHERE id = :id")
                .param("id", id)
                .query(this::toRequest)
                .optional();
    }

    /**
     * Legge la richiesta e ne blocca la riga fino alla fine della transazione: chi vuole modificare
     * la stessa richiesta aspetta, e poi la trova aggiornata.
     */
    Optional<Request> findAndLock(UUID id) {
        return jdbc.sql("SELECT * FROM requests WHERE id = :id FOR UPDATE")
                .param("id", id)
                .query(this::toRequest)
                .optional();
    }

    List<Request> findAll() {
        return jdbc.sql("SELECT * FROM requests ORDER BY received_at, id")
                .query(this::toRequest)
                .list();
    }

    /** Salva insieme stato e motivo: {@code null} cancella quello di un errore ormai superato. */
    void saveStatus(UUID id, RequestStatus status, String failureReason) {
        jdbc.sql("UPDATE requests SET status = :status, failure_reason = :reason WHERE id = :id")
                .param("status", status.name())
                .param("reason", clean(failureReason))
                .param("id", id)
                .update();
    }

    void saveExtractedText(UUID id, String extractedText) {
        jdbc.sql("UPDATE requests SET extracted_text = :text WHERE id = :id")
                .param("text", clean(extractedText))
                .param("id", id)
                .update();
    }

    void saveInterpretation(UUID id, String interpretationJson) {
        jdbc.sql("UPDATE requests SET interpretation_json = :json WHERE id = :id")
                .param("json", clean(interpretationJson))
                .param("id", id)
                .update();
    }

    void saveOutcome(UUID id, Outcome outcome) {
        jdbc.sql("""
                UPDATE requests
                SET outcome_type = :type, outcome_json = :json, outcome_errors = :errors,
                    outcome_warnings = :warnings
                WHERE id = :id
                """)
                .param("type", outcome.type().name())
                .param("json", clean(outcome.json()))
                .param("errors", toJson(outcome.errors()))
                .param("warnings", toJson(outcome.warnings()))
                .param("id", id)
                .update();
    }

    void saveForwardingAttempts(UUID id, int attempts) {
        jdbc.sql("UPDATE requests SET forwarding_attempts = :attempts WHERE id = :id")
                .param("attempts", attempts)
                .param("id", id)
                .update();
    }

    void insertLogEntry(UUID requestId, RequestLogEntry entry) {
        jdbc.sql("""
                INSERT INTO request_logs (request_id, at, from_status, to_status, detail)
                VALUES (:requestId, :at, :from, :to, :detail)
                """)
                .param("requestId", requestId)
                .param("at", toColumn(entry.at()))
                .param("from", entry.from() == null ? null : entry.from().name())
                .param("to", entry.to().name())
                .param("detail", clean(entry.detail()))
                .update();
    }

    List<RequestLogEntry> history(UUID requestId) {
        return jdbc.sql("SELECT * FROM request_logs WHERE request_id = :requestId ORDER BY id")
                .param("requestId", requestId)
                .query(RequestRepository::toLogEntry)
                .list();
    }

    private Request toRequest(ResultSet row, int rowNumber) throws SQLException {
        UUID id = row.getObject("id", UUID.class);
        return new Request(
                id,
                Channel.valueOf(row.getString("channel")),
                row.getString("external_message_id"),
                row.getString("sender"),
                row.getString("customer_id"),
                toInstant(row, "received_at"),
                row.getString("content"),
                attachments(id),
                RequestStatus.valueOf(row.getString("status")),
                row.getString("failure_reason"),
                row.getString("extracted_text"),
                row.getString("interpretation_json"),
                toOutcome(row),
                row.getInt("forwarding_attempts"));
    }

    private List<Attachment> attachments(UUID requestId) {
        return jdbc.sql("SELECT * FROM attachments WHERE request_id = :requestId ORDER BY position")
                .param("requestId", requestId)
                .query((row, rowNumber) -> new Attachment(
                        row.getString("file_name"),
                        row.getString("content_type"),
                        Path.of(row.getString("path"))))
                .list();
    }

    private Outcome toOutcome(ResultSet row) throws SQLException {
        String type = row.getString("outcome_type");
        if (type == null) {
            return null;
        }
        return new Outcome(
                OutcomeType.valueOf(type),
                row.getString("outcome_json"),
                fromJson(row.getString("outcome_errors"), new TypeReference<List<OutcomeError>>() { }),
                fromJson(row.getString("outcome_warnings"), new TypeReference<List<String>>() { }));
    }

    private static RequestLogEntry toLogEntry(ResultSet row, int rowNumber) throws SQLException {
        String from = row.getString("from_status");
        return new RequestLogEntry(
                toInstant(row, "at"),
                from == null ? null : RequestStatus.valueOf(from),
                RequestStatus.valueOf(row.getString("to_status")),
                row.getString("detail"));
    }

    /**
     * Toglie il carattere nullo, che PostgreSQL rifiuta: può comparire nel testo estratto da un PDF e
     * farebbe fallire il salvataggio.
     */
    private static String clean(String text) {
        return text == null ? null : text.replace("\0", "");
    }

    /** Il driver di PostgreSQL accetta {@link OffsetDateTime}, non {@link Instant}. */
    private static OffsetDateTime toColumn(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private static Instant toInstant(ResultSet row, String column) throws SQLException {
        return row.getObject(column, OffsetDateTime.class).toInstant();
    }

    private String toJson(List<?> values) {
        try {
            return json.writeValueAsString(values);
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException(e);
        }
    }

    private <T> T fromJson(String text, TypeReference<T> type) {
        try {
            return json.readValue(text, type);
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException(e);
        }
    }
}
