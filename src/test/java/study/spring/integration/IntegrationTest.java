package study.spring.integration;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.support.CronExpression;

import static org.junit.jupiter.api.Assertions.*;

class IntegrationTest {
    static class PriceBook {
        private final Map<String, Integer> prices = new HashMap<>(Map.of("tea", 12, "rice", 8));
        private int reads;

        @Cacheable("prices")
        public int price(String sku) {
            reads++;
            return prices.get(sku);
        }

        @CacheEvict("prices")
        public void reprice(String sku) {
            prices.computeIfPresent(sku, (key, value) -> value + 1);
        }

        public int reads() {
            return reads;
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableCaching
    static class CacheConfig {
        @Bean ConcurrentMapCacheManager cacheManager() {
            return new ConcurrentMapCacheManager("prices");
        }

        @Bean PriceBook prices() {
            return new PriceBook();
        }
    }

    @Test
    void cachesBySkuAndEvictsOneKey() {
        try (var context = new AnnotationConfigApplicationContext(CacheConfig.class)) {
            var prices = context.getBean(PriceBook.class);
            assertEquals(12, prices.price("tea"));
            assertEquals(12, prices.price("tea"));
            assertEquals(8, prices.price("rice"));
            assertEquals(2, prices.reads());
            prices.reprice("tea");
            assertEquals(8, prices.price("rice"));
            assertEquals(13, prices.price("tea"));
            assertEquals(3, prices.reads());
        }
    }

    static class Exporter {
        @Async("exportPool")
        public CompletableFuture<String> export(int rows) {
            if (rows < 1) {
                throw new IllegalArgumentException("empty export");
            }
            return CompletableFuture.completedFuture(Thread.currentThread().getName());
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAsync
    static class ExportConfig {
        @Bean ThreadPoolTaskExecutor exportPool() {
            var pool = new ThreadPoolTaskExecutor();
            pool.setCorePoolSize(1);
            pool.setMaxPoolSize(1);
            pool.setQueueCapacity(4);
            pool.setThreadNamePrefix("export-worker-");
            return pool;
        }

        @Bean Exporter exporter() {
            return new Exporter();
        }
    }

    @Test
    void asyncResultCarriesWorkerAndFailure() throws Exception {
        try (var context = new AnnotationConfigApplicationContext(ExportConfig.class)) {
            var exporter = context.getBean(Exporter.class);
            String worker = exporter.export(1).get(5, TimeUnit.SECONDS);
            assertNotEquals(Thread.currentThread().getName(), worker);
            assertTrue(worker.startsWith("export-worker-"));
            var failure = assertThrows(ExecutionException.class,
                    () -> exporter.export(0).get(5, TimeUnit.SECONDS));
            assertInstanceOf(IllegalArgumentException.class, failure.getCause());
        }
    }

    static class BusinessCalendar {
        static final String WEEKDAYS = "0 0 9 * * MON-FRI";

        @Scheduled(cron = WEEKDAYS, zone = "Asia/Shanghai")
        public void open() {
            // 排班例子只关心触发时刻。实际系统可在这里创建当天的工作单。
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    static class CalendarConfig {
        @Bean ThreadPoolTaskScheduler taskScheduler() {
            return new ThreadPoolTaskScheduler();
        }

        @Bean BusinessCalendar calendar() {
            return new BusinessCalendar();
        }
    }

    @Test
    void registersScheduleAndSkipsWeekend() {
        try (var context = new AnnotationConfigApplicationContext(CalendarConfig.class)) {
            var registrar = context.getBean(ScheduledAnnotationBeanPostProcessor.class);
            assertEquals(1, registrar.getScheduledTasks().size());
            var fridayOpening = LocalDateTime.of(2026, 11, 27, 9, 0);
            var cron = CronExpression.parse(BusinessCalendar.WEEKDAYS);
            assertEquals(fridayOpening.plusDays(3), cron.next(fridayOpening));
        }
    }
}
