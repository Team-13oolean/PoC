-- Tabelle del nucleo comune. Scelte motivate in docs/decisioni/002-persistenza-richieste.md
-- Flyway esegue ogni file una volta sola: per cambiare lo schema si aggiunge un file V2__...sql

CREATE TABLE requests (
    id                  uuid PRIMARY KEY,
    channel             text NOT NULL,
    external_message_id text NOT NULL,
    sender              text NOT NULL,
    customer_id         text,
    received_at         timestamptz NOT NULL,
    content             text NOT NULL,
    status              text NOT NULL,
    failure_reason      text,
    extracted_text      text,
    interpretation_json text,
    -- Risultato della Validazione: vuoto finché non c'è. errors e warnings contengono una lista JSON
    outcome_type        text,
    outcome_json        text,
    outcome_errors      text,
    outcome_warnings    text,
    forwarding_attempts int  NOT NULL DEFAULT 0,
    -- Lo stesso messaggio si registra una volta sola
    UNIQUE (channel, external_message_id)
);

-- Solo i dati degli allegati: i file stanno su disco, in path
CREATE TABLE attachments (
    request_id   uuid NOT NULL REFERENCES requests (id),
    position     int  NOT NULL,
    file_name    text,
    content_type text,
    path         text NOT NULL,
    PRIMARY KEY (request_id, position)
);

CREATE TABLE request_logs (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    request_id  uuid NOT NULL REFERENCES requests (id),
    at          timestamptz NOT NULL,
    from_status text,
    to_status   text NOT NULL,
    detail      text
);
