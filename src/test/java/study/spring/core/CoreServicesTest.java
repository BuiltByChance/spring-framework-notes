package study.spring.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.MutablePropertyValues;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.event.EventListener;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.core.convert.support.DefaultConversionService;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.SimpleEvaluationContext;
import org.springframework.validation.DataBinder;
import org.springframework.validation.Errors;
import org.springframework.validation.Validator;

import static org.junit.jupiter.api.Assertions.*;

class CoreServicesTest {
    record OrderPlaced(String orderId) {}

    static class AuditLog {
        final List<String> entries = new ArrayList<>();
        Thread handledBy;

        @EventListener
        public void record(OrderPlaced event) {
            entries.add(event.orderId());
            handledBy = Thread.currentThread();
        }
    }

    @Test
    void eventListenerRunsBeforePublishReturns() {
        try (var context = new AnnotationConfigApplicationContext(AuditLog.class)) {
            var log = context.getBean(AuditLog.class);
            context.publishEvent(new OrderPlaced("ORD-42"));
            assertEquals(List.of("ORD-42"), log.entries);
            assertSame(Thread.currentThread(), log.handledBy);
        }
    }

    @Test
    void classpathResourceCanBeReadAsStream() throws IOException {
        var resource = new DefaultResourceLoader().getResource("classpath:core/notice.txt");
        try (var input = resource.getInputStream()) {
            assertEquals("拣货完成", new String(input.readAllBytes(), StandardCharsets.UTF_8).strip());
        }
    }

    @Test
    void messageSourceResolvesLocaleAndArguments() {
        var messages = new ResourceBundleMessageSource();
        messages.setBasename("core.messages");
        messages.setDefaultEncoding("UTF-8");
        messages.setFallbackToSystemLocale(false);
        Object[] order = {"ORD-42"};
        assertEquals("Order ORD-42 is ready", messages.getMessage("order.ready", order, Locale.ENGLISH));
        assertEquals("订单 ORD-42 已就绪", messages.getMessage("order.ready", order, Locale.SIMPLIFIED_CHINESE));
    }

    public record Sku(String value) {}

    public static class StockRequest {
        private Sku sku;
        private int quantity;
        private boolean approved;

        public Sku getSku() {
            return sku;
        }

        public void setSku(Sku sku) {
            this.sku = sku;
        }

        public int getQuantity() {
            return quantity;
        }

        public void setQuantity(int quantity) {
            this.quantity = quantity;
        }

        public boolean isApproved() {
            return approved;
        }

        public void setApproved(boolean approved) {
            this.approved = approved;
        }
    }

    private DataBinder stockBinder(StockRequest form) {
        var conversions = new DefaultConversionService();
        conversions.addConverter(String.class, Sku.class, raw -> new Sku(raw.strip().toUpperCase(Locale.ROOT)));
        var binder = new DataBinder(form, "stock");
        binder.setConversionService(conversions);
        binder.setAllowedFields("sku", "quantity");
        return binder;
    }

    @Test
    void bindingConvertsAllowedFieldsAndReportsSuppressedOnes() {
        var form = new StockRequest();
        var binder = stockBinder(form);
        binder.bind(new MutablePropertyValues(Map.of("sku", " box-4 ", "quantity", "2", "approved", "true")));
        assertEquals(new Sku("BOX-4"), form.getSku());
        assertEquals(2, form.getQuantity());
        assertFalse(form.isApproved());
        assertArrayEquals(new String[]{"approved"}, binder.getBindingResult().getSuppressedFields());
        assertFalse(binder.getBindingResult().hasErrors());
    }

    static class PositiveQuantity implements Validator {
        @Override
        public boolean supports(Class<?> type) {
            return StockRequest.class.isAssignableFrom(type);
        }

        @Override
        public void validate(Object target, Errors errors) {
            if (((StockRequest) target).getQuantity() <= 0) {
                errors.rejectValue("quantity", "quantity.positive");
            }
        }
    }

    @Test
    void bindingAndValidationReportDifferentErrors() {
        var malformed = stockBinder(new StockRequest());
        malformed.bind(new MutablePropertyValues(Map.of("quantity", "two")));
        var bindingError = malformed.getBindingResult().getFieldError("quantity");
        assertNotNull(bindingError);
        assertTrue(bindingError.isBindingFailure());
        assertEquals("typeMismatch", bindingError.getCode());

        var nonPositive = stockBinder(new StockRequest());
        nonPositive.addValidators(new PositiveQuantity());
        nonPositive.bind(new MutablePropertyValues(Map.of("quantity", "0")));
        assertFalse(nonPositive.getBindingResult().hasErrors());
        nonPositive.validate();
        var ruleError = nonPositive.getBindingResult().getFieldError("quantity");
        assertNotNull(ruleError);
        assertFalse(ruleError.isBindingFailure());
        assertEquals("quantity.positive", ruleError.getCode());
    }

    @Test
    void spelReadsRootPropertyAndThresholdVariable() {
        var expression = new SpelExpressionParser().parseExpression("quantity >= #limit");
        var evaluation = SimpleEvaluationContext.forReadOnlyDataBinding().build();
        evaluation.setVariable("limit", 10);
        var form = new StockRequest();
        form.setQuantity(9);
        assertEquals(Boolean.FALSE, expression.getValue(evaluation, form, Boolean.class));
        form.setQuantity(10);
        assertEquals(Boolean.TRUE, expression.getValue(evaluation, form, Boolean.class));
    }
}
