package io.app.ingestion;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.notFound;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.serverError;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

/**
 * Test di unità del client HTTP verso il servizio di anagrafica contatti simulato con WireMock.
 */
@WireMockTest
class HttpCustomerDirectoryClientTest {

    @Test
    void returnsCustomerIdWhenContactExistsAndIsActive(WireMockRuntimeInfo wireMock) {
        stubFor(get(urlPathEqualTo("/api/v1/anagrafica/contatti"))
                .withQueryParam("email", equalTo("ordini@cliente-c001.example.com"))
                .willReturn(okJson("""
                        {
                          "codiceCliente": "CLI-001",
                          "denominazione": "Organizzazione Cliente C001",
                          "localita": "Sede Operativa Nord",
                          "attivo": true,
                          "tenantId": "tenant-demo"
                        }
                        """)));

        HttpCustomerDirectoryClient client = newClient(wireMock);

        assertThat(client.findCustomerIdByEmail("ordini@cliente-c001.example.com"))
                .contains("CLI-001");
    }

    @Test
    void returnsEmptyWhenContactIsInactive(WireMockRuntimeInfo wireMock) {
        stubFor(get(urlPathEqualTo("/api/v1/anagrafica/contatti"))
                .withQueryParam("email", equalTo("disattivo@cliente-c002.example.com"))
                .willReturn(okJson("""
                        {
                          "codiceCliente": "CLI-002",
                          "attivo": false
                        }
                        """)));

        HttpCustomerDirectoryClient client = newClient(wireMock);

        assertThat(client.findCustomerIdByEmail("disattivo@cliente-c002.example.com")).isEmpty();
    }

    @Test
    void returnsEmptyWhenContactIsNotFound(WireMockRuntimeInfo wireMock) {
        stubFor(get(urlPathEqualTo("/api/v1/anagrafica/contatti"))
                .withQueryParam("email", equalTo("ignoto@esterno.example.com"))
                .willReturn(notFound()));

        HttpCustomerDirectoryClient client = newClient(wireMock);

        assertThat(client.findCustomerIdByEmail("ignoto@esterno.example.com")).isEmpty();
    }

    @Test
    void returnsEmptyGracefullyOnServerErrorOrBlankEmail(WireMockRuntimeInfo wireMock) {
        stubFor(get(urlPathEqualTo("/api/v1/anagrafica/contatti"))
                .withQueryParam("email", equalTo("errore@cliente-c003.example.com"))
                .willReturn(serverError()));

        HttpCustomerDirectoryClient client = newClient(wireMock);

        assertThat(client.findCustomerIdByEmail("errore@cliente-c003.example.com")).isEmpty();
        assertThat(client.findCustomerIdByEmail("   ")).isEmpty();
        assertThat(client.findCustomerIdByEmail(null)).isEmpty();
    }

    private static HttpCustomerDirectoryClient newClient(WireMockRuntimeInfo wireMock) {
        CustomerDirectoryProperties props = new CustomerDirectoryProperties(
                wireMock.getHttpBaseUrl(),
                Duration.ofSeconds(2));
        return new HttpCustomerDirectoryClient(props, RestClient.builder());
    }
}
