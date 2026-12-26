package io.app.ingestion;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.net.http.HttpClient;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Client HTTP verso il servizio di anagrafica contatti (simulato in locale da WireMock
 * su {@code GET /api/v1/anagrafica/contatti?email=...}).
 */
public class HttpCustomerDirectoryClient implements CustomerDirectoryClient {

    private static final Logger log = LoggerFactory.getLogger(HttpCustomerDirectoryClient.class);

    private final RestClient restClient;

    public HttpCustomerDirectoryClient(
            CustomerDirectoryProperties properties,
            RestClient.Builder restClientBuilder) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.timeout())
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.timeout());

        this.restClient = restClientBuilder.clone()
                .baseUrl(properties.baseUrl())
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public Optional<String> findCustomerIdByEmail(String email) {
        if (email == null || email.isBlank()) {
            return Optional.empty();
        }
        try {
            ContactResponse response = restClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/api/v1/anagrafica/contatti")
                            .queryParam("email", email.strip())
                            .build())
                    .retrieve()
                    .body(ContactResponse.class);

            if (response == null || response.codiceCliente() == null || response.codiceCliente().isBlank()) {
                log.info("Risposta anagrafica priva di codiceCliente per il mittente {}", email);
                return Optional.empty();
            }
            if (Boolean.FALSE.equals(response.attivo())) {
                log.warn("Cliente {} associato al mittente {} risulta disattivato in anagrafica",
                        response.codiceCliente(), email);
                return Optional.empty();
            }
            return Optional.of(response.codiceCliente().strip());
        } catch (HttpClientErrorException.NotFound e) {
            log.info("Mittente {} non presente in anagrafica: customerId impostato a null", email);
            return Optional.empty();
        } catch (RestClientException e) {
            log.warn("Errore durante la consultazione dell'anagrafica per {}: {}", email, e.getMessage());
            return Optional.empty();
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ContactResponse(
            String codiceCliente,
            String denominazione,
            String localita,
            Boolean attivo,
            String tenantId) {
    }
}
