package study.spring.casebook;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringJUnitWebConfig(ReservationFlowTest.Config.class)
class ReservationFlowTest {
    record Request(String sku, int quantity) {}

    static class OutOfStock extends RuntimeException {}

    static class Reservations {
        private final JdbcTemplate jdbc;

        Reservations(JdbcTemplate jdbc) {
            this.jdbc = jdbc;
        }

        @Transactional
        public void reserve(Request request) {
            jdbc.update("insert into reservation(sku, qty) values (?, ?)", request.sku(), request.quantity());
            int changed = jdbc.update("update stock set qty = qty - ? where sku = ? and qty >= ?",
                    request.quantity(), request.sku(), request.quantity());
            if (changed == 0) {
                throw new OutOfStock();
            }
        }
    }

    @RestController
    static class ReservationController {
        private final Reservations reservations;

        ReservationController(Reservations reservations) {
            this.reservations = reservations;
        }

        @PostMapping("/reservations")
        @ResponseStatus(HttpStatus.CREATED)
        public void create(@RequestBody Request request) {
            if (request.quantity() <= 0) {
                throw new IllegalArgumentException("quantity must be positive");
            }
            reservations.reserve(request);
        }

        @ExceptionHandler(OutOfStock.class)
        @ResponseStatus(HttpStatus.CONFLICT)
        public void outOfStock() {}

        @ExceptionHandler(IllegalArgumentException.class)
        @ResponseStatus(HttpStatus.BAD_REQUEST)
        public void invalidQuantity() {}
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebMvc
    @EnableTransactionManagement
    static class Config {
        @Bean(destroyMethod = "shutdown") DataSource dataSource() {
            return new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2)
                    .generateUniqueName(true).addScript("classpath:casebook/stock.sql").build();
        }

        @Bean JdbcTemplate jdbc(DataSource db) {
            return new JdbcTemplate(db);
        }

        @Bean JdbcTransactionManager transactionManager(DataSource db) {
            return new JdbcTransactionManager(db);
        }

        @Bean Reservations reservations(JdbcTemplate jdbc) {
            return new Reservations(jdbc);
        }

        @Bean ReservationController controller(Reservations service) {
            return new ReservationController(service);
        }
    }

    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    MockMvc mvc;

    @BeforeEach
    void seedStock() {
        jdbc.update("delete from reservation");
        jdbc.update("delete from stock");
        jdbc.update("insert into stock(sku, qty) values (?, ?)", "tea", 3);
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    void commitsReservationAndDeductsStock() throws Exception {
        reserve(2, 201);
        assertState(1, 1);
    }

    @Test
    void shortageRollsBackReservation() throws Exception {
        reserve(4, 409);
        assertState(3, 0);
    }

    @Test
    void rejectsZeroBeforeWriting() throws Exception {
        reserve(0, 400);
        assertState(3, 0);
    }

    private void reserve(int quantity, int expectedStatus) throws Exception {
        mvc.perform(post("/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku":"tea","quantity":%d}
                                """.formatted(quantity)))
                .andExpect(status().is(expectedStatus));
    }

    private void assertState(int remaining, int reservations) {
        assertEquals(remaining, jdbc.queryForObject("select qty from stock where sku = 'tea'", Integer.class));
        assertEquals(reservations, jdbc.queryForObject("select count(*) from reservation", Integer.class));
    }
}
