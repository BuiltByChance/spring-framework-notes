package study.spring.web;

import java.net.URI;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestController
@RequestMapping("/orders")
class OrdersApi {
    record NewOrder(String sku, int units) {}
    record Order(long id, String sku, int units) {}

    private final Map<Long, Order> orders = new ConcurrentHashMap<>(Map.of(
            7L, new Order(7, "PEN", 2),
            8L, new Order(8, "BOOK", 1)));
    private final AtomicLong nextId = new AtomicLong(9);

    @GetMapping("/{id}")
    Order find(@PathVariable("id") long id) {
        Order order = orders.get(id);
        if (order == null) {
            throw new OrderMissing(id);
        }
        return order;
    }

    @GetMapping
    List<Order> list(@RequestParam(name = "minUnits", defaultValue = "1") int minUnits) {
        return orders.values().stream()
                .filter(order -> order.units() >= minUnits)
                .sorted(Comparator.comparingLong(Order::id))
                .toList();
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Order> create(@RequestBody NewOrder input) {
        long id = nextId.getAndIncrement();
        Order order = new Order(id, input.sku(), input.units());
        orders.put(id, order);
        return ResponseEntity.created(URI.create("/orders/" + id)).body(order);
    }

    static class OrderMissing extends RuntimeException {
        OrderMissing(long id) {
            super("Order " + id + " was not found");
        }
    }

    @RestControllerAdvice(assignableTypes = OrdersApi.class)
    static class Errors {
        @ExceptionHandler(OrderMissing.class)
        ProblemDetail missing(OrderMissing error) {
            return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, error.getMessage());
        }
    }
}
