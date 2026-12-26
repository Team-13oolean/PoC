package io.app.ingestion;

import io.app.core.RequestService;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.client.RestClient;

/**
 * Configurazione Spring del modulo di acquisizione ({@code io.app.ingestion}).
 *
 * <p>{@link EmailPollingScheduler} risolve {@link RequestService} tramite {@link ObjectProvider}
 * così da funzionare indipendentemente dall'ordine di registrazione dei bean e senza impedire
 * l'avvio del contesto applicativo finché l'implementazione persistente del core (#2) non è collegata.
 */
@Configuration
@EnableScheduling
@EnableConfigurationProperties({EmailIngestionProperties.class, CustomerDirectoryProperties.class})
class IngestionConfig {

    @Bean
    @ConditionalOnMissingBean(Clock.class)
    Clock ingestionClock() {
        return Clock.systemUTC();
    }

    @Bean
    MimeEmailParser mimeEmailParser(EmailIngestionProperties properties, Clock ingestionClock) {
        return new MimeEmailParser(properties, ingestionClock);
    }

    @Bean
    EmailMailboxClient emailMailboxClient(EmailIngestionProperties properties, MimeEmailParser mimeEmailParser) {
        return new JakartaEmailMailboxClient(properties, mimeEmailParser);
    }

    @Bean
    CustomerDirectoryClient customerDirectoryClient(
            CustomerDirectoryProperties properties,
            RestClient.Builder restClientBuilder) {
        return new HttpCustomerDirectoryClient(properties, restClientBuilder);
    }

    @Bean
    @ConditionalOnProperty(
            prefix = "app.ingestion.mail",
            name = "enabled",
            havingValue = "true",
            matchIfMissing = true)
    EmailPollingScheduler emailPollingScheduler(
            EmailMailboxClient mailboxClient,
            CustomerDirectoryClient customerDirectoryClient,
            ObjectProvider<RequestService> requestServiceProvider) {
        return new EmailPollingScheduler(mailboxClient, customerDirectoryClient, requestServiceProvider);
    }
}
