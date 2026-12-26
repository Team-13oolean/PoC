# 001 – Protocollo e libreria per la lettura della casella e-mail

- **Modulo:** acquisizione
- **Data:** 2026-12-26
- **Stato:** accettata

## Contesto

Il modulo di acquisizione (`io.app.ingestion`) deve monitorare in modo continuo una casella di posta
elettronica configurata e acquisire automaticamente mittente, oggetto, testo e allegati dei nuovi
messaggi (requisiti `R1-F-O`, `R2-F-O`, `R3-F-O`, `R7-F-O`, `R14-F-O` dell'*Analisi dei Requisiti*),
risolvendo l'identificativo cliente tramite l'anagrafica e registrando la richiesta nel nucleo comune
(`io.app.core`) in stato `RECEIVED` con pubblicazione dell'evento `RequestReceived`.

La documentazione di progetto non impone una libreria o un protocollo specifico per la posta in
ingresso (il protocollo SMTP è indicato solo per il servizio di posta in uscita). La scelta doveva
soddisfare tre vincoli operativi:

1. trasferibilità diretta all'MVP su caselle aziendali reali (tipicamente accessibili via IMAP/IMAPS);
2. integrazione con lo stack Docker Compose comune del gruppo (`infrastructure/docker-compose.yml`),
   dove il servizio `app-mailpit` (`axllent/mailpit`) **non supporta IMAP**, ma espone SMTP (`1025`),
   Web UI/API HTTP (`8025`) e un server **POP3** integrato (`1110`, attivabile tramite `MP_POP3_AUTH`);
3. esecuzione autonoma e deterministica dei test di unità (`TU-8`–`TU-11`) e di integrazione (`TI-1`)
   nella pipeline CI (`./mvnw verify`) senza dipendere da container manuali.

## Alternative valutate

1. **Jakarta Mail (`spring-boot-starter-mail` / Eclipse Angus Mail) + `@Scheduled` di Spring, con
   GreenMail (`greenmail-junit5`) nei test automatici**
   - *Pro:* dipendenza ufficiale gestita dal BOM di Spring Boot 3.3.5 (nessuna gestione manuale delle
     versioni); una sola API standard (`jakarta.mail.Store`, `Folder`, `MimeMessage`, `Multipart`)
     supporta nativamente sia **IMAP/IMAPS** sia **POP3/POP3S** cambiando solo la configurazione
     esterna (`application.yml`); controllo diretto sul parsing MIME ricorsivo, sugli allegati non
     supportati o illeggibili (`UC 1.1.1` / `TU-10`), sugli errori di accesso alla casella (`UC 6` /
     `TU-11`) e sullo scarto dei duplicati tramite `Message-ID` (`UC 10.1` / `TU-9`).
   - *Contro:* richiede l'implementazione esplicita dell'apertura/chiusura della cartella e della visita
     delle parti MIME multipart.

2. **Spring Integration Mail (`spring-integration-mail` – `ImapMailReceiver` / `Pop3MailReceiver`)**
   - *Pro:* fornisce adattatori di polling già predisposti per IMAP e POP3.
   - *Contro:* introduce l'intero modello a canali e DSL di Spring Integration per un solo adattatore
     in ingresso, rendendo più rigida e meno leggibile la gestione fine dei casi d'errore richiesti
     dal dominio (registrazione in stato `FAILED` su allegato non supportato e log esplicito dei
     duplicati su `Message-ID`).

3. **Interrogazione dell'API REST proprietaria di Mailpit (`GET /api/v1/messages`)**
   - *Pro:* utilizzabile subito su `app-mailpit` senza esporre la porta POP3.
   - *Contro:* **scartata** perché accoppia il modulo di acquisizione a uno strumento di sviluppo
     locale; non verifica l'uso di protocolli standard di posta elettronica e non è trasferibile alle
     caselle aziendali reali dell'MVP.

## Decisione

Si adotta **`spring-boot-starter-mail` (Jakarta Mail 2.1 / Eclipse Angus Mail)** con polling
periodico tramite `@Scheduled` di Spring e protocollo selezionabile da configurazione
(`app.ingestion.mail.protocol`):

- **`imap` / `imaps`** come protocollo di riferimento per le caselle aziendali reali dell'MVP e per
  i test di integrazione automatici (`TI-1` con `com.icegreen:greenmail-junit5`), utilizzando la
  ricerca dei soli messaggi non letti (`FlagTerm` su `Flags.Flag.SEEN = false`) e la marcatura
  `SEEN` a registrazione avvenuta;
- **`pop3`** sulla porta `1110` per l'ambiente Docker Compose locale contro `app-mailpit`, aprendo la
  cartella in sola lettura (`Folder.READ_ONLY`) così da non cancellare i messaggi dalla Web UI
  (`http://localhost:8025`) e delegando lo scarto dei messaggi già acquisiti al controllo su
  `Message-ID` (in memoria nella sessione e in modo persistente tramite `RequestService.register`).

## Evidenze

- Implementazione nel package `io.app.ingestion` (`JakartaEmailMailboxClient`, `MimeEmailParser`,
  `EmailIngestionService`, `EmailPollingScheduler`).
- Test di unità in `backend/src/test/java/io/app/ingestion/` (`EmailIngestionServiceTest`,
  `MimeEmailParserTest`, `HttpCustomerDirectoryClientTest`) a copertura di `TU-8`, `TU-9`, `TU-10`
  e `TU-11`.
- Test di integrazione `EmailIngestionIT` (`TI-1`) con `GreenMail` su entrambi i protocolli (**IMAP**
  e **POP3**) e WireMock per l'anagrafica contatti, eseguito automaticamente da `./mvnw verify`.
