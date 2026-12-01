package study.spring.core;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.NoUniqueBeanDefinitionException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.UnsatisfiedDependencyException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.context.annotation.Scope;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;
import study.spring.core.scan.BulletinService;

import static org.junit.jupiter.api.Assertions.*;

class ContainerTest {
    @Configuration(proxyBeanMethods = false)
    @ComponentScan(basePackageClasses = BulletinService.class)
    static class BulletinConfig {
        @Bean
        Clock clock() {
            return Clock.fixed(Instant.parse("2025-05-01T09:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Test
    void scanAndFactoryMethodSupplyConstructorDependency() {
        try (var context = new AnnotationConfigApplicationContext(BulletinConfig.class)) {
            var bulletin = context.getBean(BulletinService.class);
            assertEquals(LocalDate.of(2025, 5, 1), bulletin.issueDate());
        }
    }

    record Channel(String name) {}
    record Routes(Channel preferred, Channel urgent, List<Channel> all) {}

    @Configuration(proxyBeanMethods = false)
    static class ChannelConfig {
        @Bean
        @Primary
        Channel mail() {
            return new Channel("mail");
        }

        @Bean
        @Qualifier("fast")
        Channel sms() {
            return new Channel("sms");
        }

        @Bean
        Routes routes(Channel preferred, @Qualifier("fast") Channel urgent, List<Channel> all) {
            return new Routes(preferred, urgent, all);
        }
    }

    @Test
    void primaryQualifierAndCollectionSelectDifferentCandidates() {
        try (var context = new AnnotationConfigApplicationContext(ChannelConfig.class)) {
            Routes routes = context.getBean(Routes.class);
            assertEquals("mail", routes.preferred().name());
            assertEquals("sms", routes.urgent().name());
            assertEquals(List.of("mail", "sms"),
                    routes.all().stream().map(Channel::name).sorted().toList());
        }
    }

    record Sender(Channel destination) {}

    @Test
    void ambiguousDependencyPreventsRefresh() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean("mail", Channel.class, () -> new Channel("mail"));
            context.registerBean("sms", Channel.class, () -> new Channel("sms"));
            context.registerBean(Sender.class);
            var failure = assertThrows(UnsatisfiedDependencyException.class, context::refresh);
            assertInstanceOf(NoUniqueBeanDefinitionException.class, failure.getMostSpecificCause());
        }
    }

    static class Ticket {}
    record Desk(Ticket assigned, ObjectProvider<Ticket> tickets) {}

    @Configuration(proxyBeanMethods = false)
    static class TicketConfig {
        @Bean
        @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
        Ticket ticket() {
            return new Ticket();
        }

        @Bean
        Desk desk(Ticket assigned, ObjectProvider<Ticket> tickets) {
            return new Desk(assigned, tickets);
        }
    }

    @Test
    void providerObtainsFreshPrototypeInsideSingleton() {
        try (var context = new AnnotationConfigApplicationContext(TicketConfig.class)) {
            var first = context.getBean(Desk.class);
            var second = context.getBean(Desk.class);
            assertSame(first, second);
            assertSame(first.assigned(), second.assigned());
            assertNotSame(first.tickets().getObject(), first.tickets().getObject());
        }
    }

    static class ManagedQueue {
        private final List<String> steps = new ArrayList<>(List.of("constructed"));

        public void open() {
            steps.add("opened");
        }

        public void stop() {
            steps.add("stopped");
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class QueueConfig {
        @Bean(initMethod = "open", destroyMethod = "stop")
        ManagedQueue queue() {
            return new ManagedQueue();
        }
    }

    @Test
    void closeTriggersSingletonDestruction() {
        ManagedQueue queue;
        try (var context = new AnnotationConfigApplicationContext(QueueConfig.class)) {
            queue = context.getBean(ManagedQueue.class);
            assertEquals(List.of("constructed", "opened"), queue.steps);
        }
        assertEquals(List.of("constructed", "opened", "stopped"), queue.steps);
    }

    record DispatchPolicy(String mode, int batchSize) {}

    @Configuration(proxyBeanMethods = false)
    static class DispatchConfig {
        @Bean
        @Profile("review")
        DispatchPolicy simulated(Environment env) {
            return new DispatchPolicy("simulated", env.getRequiredProperty("dispatch.batch", Integer.class));
        }

        @Bean
        @Profile("live")
        DispatchPolicy live() {
            return new DispatchPolicy("live", 100);
        }
    }

    @Test
    void profileSelectsDefinitionAndFirstPropertySourceWins() {
        try (var context = new AnnotationConfigApplicationContext()) {
            var env = context.getEnvironment();
            env.setActiveProfiles("review");
            env.getPropertySources().addFirst(new MapPropertySource("defaults", Map.of("dispatch.batch", "50")));
            env.getPropertySources().addFirst(new MapPropertySource("local", Map.of("dispatch.batch", "12")));
            context.register(DispatchConfig.class);
            context.refresh();
            assertEquals(new DispatchPolicy("simulated", 12), context.getBean(DispatchPolicy.class));
            assertFalse(context.containsBean("live"));
        }
    }
}
