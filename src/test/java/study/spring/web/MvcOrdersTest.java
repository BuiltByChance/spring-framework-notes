package study.spring.web;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.method.HandlerMethod;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MvcOrdersTest {
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new OrdersApi())
            .setControllerAdvice(new OrdersApi.Errors())
            .build();
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void dispatchSelectsHandlerByPathAndMethod() throws Exception {
        MvcResult result = mvc.perform(get("/orders/7"))
                .andExpect(status().isOk())
                .andReturn();

        HandlerMethod handler = assertInstanceOf(HandlerMethod.class, result.getHandler());
        assertEquals("find", handler.getMethod().getName());
        assertEquals(new OrdersApi.Order(7, "PEN", 2),
                json.readValue(result.getResponse().getContentAsByteArray(), OrdersApi.Order.class));
        mvc.perform(put("/orders/7")).andExpect(status().isMethodNotAllowed());
    }

    @Test
    void queryParametersUseDefaultsAndConversion() throws Exception {
        MvcResult all = mvc.perform(get("/orders")).andExpect(status().isOk()).andReturn();
        OrdersApi.Order pen = new OrdersApi.Order(7, "PEN", 2);
        assertArrayEquals(new OrdersApi.Order[]{pen, new OrdersApi.Order(8, "BOOK", 1)},
                json.readValue(all.getResponse().getContentAsByteArray(), OrdersApi.Order[].class));

        MvcResult filtered = mvc.perform(get("/orders").param("minUnits", "2"))
                .andExpect(status().isOk()).andReturn();
        assertArrayEquals(new OrdersApi.Order[]{pen},
                json.readValue(filtered.getResponse().getContentAsByteArray(), OrdersApi.Order[].class));
        mvc.perform(get("/orders").param("minUnits", "two")).andExpect(status().isBadRequest());
    }

    @Test
    void jsonRequestCreatesAnOrder() throws Exception {
        MvcResult created = mvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku":"PAD","units":4}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/orders/9"))
                .andReturn();
        OrdersApi.Order expected = new OrdersApi.Order(9, "PAD", 4);
        assertEquals(expected, json.readValue(created.getResponse().getContentAsByteArray(), OrdersApi.Order.class));

        MvcResult fetched = mvc.perform(get(created.getResponse().getHeader("Location")))
                .andExpect(status().isOk()).andReturn();
        assertEquals(expected, json.readValue(fetched.getResponse().getContentAsByteArray(), OrdersApi.Order.class));
    }

    @Test
    void unreadableJsonAndUnsupportedMediaTypeHaveDifferentStatuses() throws Exception {
        mvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/orders").contentType(MediaType.TEXT_PLAIN).content("PAD 4"))
                .andExpect(status().isUnsupportedMediaType());
    }

    @Test
    void domainExceptionProducesProblemDetail() throws Exception {
        MvcResult missing = mvc.perform(get("/orders/999"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andReturn();
        Map<?, ?> problem = json.readValue(missing.getResponse().getContentAsByteArray(), Map.class);
        assertEquals(404, problem.get("status"));
        assertEquals("Order 999 was not found", problem.get("detail"));
    }
}
