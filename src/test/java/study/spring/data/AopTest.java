package study.spring.data;

import java.util.ArrayList;
import java.util.List;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.context.annotation.Import;

import static org.junit.jupiter.api.Assertions.*;

class AopTest {
    interface Inventory {
        int reserve(int quantity);
        int reserveTwice(int quantity);
    }

    static class Stock implements Inventory {
        private int available = 10;

        @Override
        public int reserve(int quantity) {
            if (quantity <= 0 || quantity > available) {
                throw new IllegalArgumentException("Invalid reservation");
            }
            available -= quantity;
            return available;
        }

        @Override
        public int reserveTwice(int quantity) {
            reserve(quantity);
            return reserve(quantity);
        }
    }

    @Aspect
    static class ReservationTrace {
        private final List<String> events = new ArrayList<>();

        @Around("execution(* study.spring.data..*.reserve(..))")
        public Object record(ProceedingJoinPoint call) throws Throwable {
            events.add("enter");
            try {
                Object remaining = call.proceed();
                events.add("remaining=" + remaining);
                return remaining;
            } catch (Throwable failure) {
                events.add("failed=" + failure.getClass().getSimpleName());
                throw failure;
            }
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class Beans {
        @Bean Stock stock() { return new Stock(); }
        @Bean ReservationTrace trace() { return new ReservationTrace(); }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAspectJAutoProxy
    @Import(Beans.class)
    static class InterfaceProxyConfig {}

    @Configuration(proxyBeanMethods = false)
    @EnableAspectJAutoProxy(proxyTargetClass = true)
    @Import(Beans.class)
    static class ClassProxyConfig {}

    @Test
    void proxyTypeFollowsConfiguration() {
        try (var context = new AnnotationConfigApplicationContext(InterfaceProxyConfig.class)) {
            Inventory stock = context.getBean(Inventory.class);
            assertTrue(AopUtils.isJdkDynamicProxy(stock));
            assertFalse(stock instanceof Stock);
            assertEquals(9, stock.reserve(1));
        }
        try (var context = new AnnotationConfigApplicationContext(ClassProxyConfig.class)) {
            Stock stock = context.getBean(Stock.class);
            assertTrue(AopUtils.isCglibProxy(stock));
            assertEquals(9, stock.reserve(1));
        }
    }

    @Test
    void aroundAdviceObservesReturnAndFailure() {
        try (var context = new AnnotationConfigApplicationContext(InterfaceProxyConfig.class)) {
            Inventory stock = context.getBean(Inventory.class);
            assertEquals(8, stock.reserve(2));
            assertThrows(IllegalArgumentException.class, () -> stock.reserve(9));
            assertEquals(List.of("enter", "remaining=8", "enter", "failed=IllegalArgumentException"),
                    context.getBean(ReservationTrace.class).events);
        }
    }

    @Test
    void selfInvocationSkipsAdvice() {
        try (var context = new AnnotationConfigApplicationContext(InterfaceProxyConfig.class)) {
            Inventory stock = context.getBean(Inventory.class);
            List<String> events = context.getBean(ReservationTrace.class).events;
            assertEquals(6, stock.reserveTwice(2));
            assertTrue(events.isEmpty());
            assertEquals(5, stock.reserve(1));
            assertEquals(List.of("enter", "remaining=5"), events);
        }
    }
}
