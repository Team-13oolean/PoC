package io.app.shared;

/** Motivo di un errore. I test controllano questo codice, non il messaggio. */
public enum ErrorCode {

    // Richiesta
    ID_RICHIESTA_ASSENTE,
    CLIENTE_ASSENTE,
    TESTO_VUOTO,
    ERRORE_TECNICO_LLM,

    // Ordine
    RIGHE_ASSENTI,
    TESTO_ORIGINE_NON_TROVATO,
    QUANTITA_ASSENTE,
    QUANTITA_INCERTA,
    QUANTITA_AMBIGUA,
    QUANTITA_NON_INTERA_POSITIVA,
    QUANTITA_DISCORDANTE,

    // Codice articolo, in ordini e assistenza
    CODICE_ASSENTE,
    CODICE_FUORI_FORMATO,
    CODICE_AMBIGUO,
    CODICE_DISCORDANTE,

    // Assistenza
    OGGETTO_ASSENTE,
    DESCRIZIONE_ASSENTE,
    RIFERIMENTO_ORDINE_ASSENTE,

    // Comuni
    SEGNAPOSTO_INESISTENTE,
    SCHEMA_NON_RISPETTATO
}
