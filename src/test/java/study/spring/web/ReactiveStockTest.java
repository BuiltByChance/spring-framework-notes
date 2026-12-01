package study.spring.web;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.HttpHandlerConnector;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ReactiveStockTest {
    record Stock(String sku, int available) {}

    private final Map<String, Stock> inventory = Map.of("PEN", new Stock("PEN", 6));
    private final RouterFunction<ServerResponse> routes = RouterFunctions.route()
            .GET("/stock/{sku}", this::findStock)
            .build();

    private Mono<ServerResponse> findStock(ServerRequest request) {
        return Mono.justOrEmpty(inventory.get(request.pathVariable("sku")))
                .flatMap(stock -> ServerResponse.ok().contentType(MediaType.APPLICATION_JSON).bodyValue(stock))
                .switchIfEmpty(ServerResponse.notFound().build());
    }

    @Test
    void routerMapsStockAndEmptyResultToHttp() {
        WebTestClient http = WebTestClient.bindToRouterFunction(routes).build();

        http.get().uri("/stock/PEN").exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectBody(Stock.class).isEqualTo(new Stock("PEN", 6));
        http.get().uri("/stock/UNKNOWN").exchange()
                .expectStatus().isNotFound()
                .expectBody().isEmpty();
    }

    @Test
    void webClientStartsOnSubscriptionAndSignalsHttpErrors() {
        AtomicInteger exchanges = new AtomicInteger();
        WebClient client = WebClient.builder()
                .baseUrl("https://inventory.example")
                .clientConnector(new HttpHandlerConnector(RouterFunctions.toHttpHandler(routes)))
                .filter((request, next) -> {
                    exchanges.incrementAndGet();
                    return next.exchange(request);
                })
                .build();

        Mono<Stock> pending = client.get().uri("/stock/PEN").retrieve().bodyToMono(Stock.class);
        assertEquals(0, exchanges.get());
        StepVerifier.create(pending).expectNext(new Stock("PEN", 6)).verifyComplete();
        assertEquals(1, exchanges.get());

        Mono<Stock> missing = client.get().uri("/stock/UNKNOWN").retrieve().bodyToMono(Stock.class);
        StepVerifier.create(missing).expectError(WebClientResponseException.NotFound.class).verify();
    }

    @Test
    void subscriberControlsHowManyChangesItRequests() {
        AtomicLong requested = new AtomicLong();
        Flux<Integer> levels = Flux.fromIterable(List.of(6, 4, 3)).doOnRequest(requested::addAndGet);

        StepVerifier.create(levels, 0)
                .expectSubscription()
                .then(() -> assertEquals(0, requested.get()))
                .thenRequest(1).expectNext(6)
                .then(() -> assertEquals(1, requested.get()))
                .thenRequest(2).expectNext(4, 3)
                .verifyComplete();
        assertEquals(3, requested.get());
    }

    @Test
    void periodicRefreshUsesVirtualTime() {
        StepVerifier.withVirtualTime(() -> Flux.interval(Duration.ofSeconds(2)).take(2))
                .expectSubscription()
                .expectNoEvent(Duration.ofSeconds(1))
                .thenAwait(Duration.ofSeconds(1)).expectNext(0L)
                .thenAwait(Duration.ofSeconds(2)).expectNext(1L)
                .expectComplete()
                .verify(Duration.ofSeconds(5));
    }
}
