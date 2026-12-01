package study.spring.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class RestClientStockTest {
    record Stock(String sku, int available) {}

    private final RestClient.Builder builder = RestClient.builder().baseUrl("https://inventory.example");
    private final MockRestServiceServer upstream = MockRestServiceServer.bindTo(builder).build();
    private final RestClient inventory = builder.build();

    private Stock find(String sku) {
        return inventory.get().uri("/stock/{sku}", sku).retrieve().body(Stock.class);
    }

    @Test
    void expandsUriAndReadsStockFromJson() {
        upstream.expect(requestTo("https://inventory.example/stock/PEN"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {"sku":"PEN","available":6}
                        """, MediaType.APPLICATION_JSON));

        assertEquals(new Stock("PEN", 6), find("PEN"));
        upstream.verify();
    }

    @Test
    void unavailableUpstreamRaisesStatusException() {
        upstream.expect(requestTo("https://inventory.example/stock/PEN"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        HttpServerErrorException error = assertThrows(HttpServerErrorException.class, () -> find("PEN"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.getStatusCode());
        upstream.verify();
    }
}
