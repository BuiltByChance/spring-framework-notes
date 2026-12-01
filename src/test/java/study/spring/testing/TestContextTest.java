package study.spring.testing;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.test.context.TestContextManager;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.*;

@SpringJUnitConfig(TestContextTest.Config.class)
@TestPropertySource(properties = "stock.alert-threshold=4")
class TestContextTest {
    record StockAlert(int threshold) {
        boolean shouldAlert(int remaining) {
            return remaining < threshold;
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class Config {
        @Bean StockAlert stockAlert(@Value("${stock.alert-threshold:2}") int threshold) {
            return new StockAlert(threshold);
        }

        @Bean(destroyMethod = "shutdown") DataSource dataSource() {
            return new EmbeddedDatabaseBuilder().generateUniqueName(true)
                    .setType(EmbeddedDatabaseType.H2)
                    .addScript("classpath:testing/schema.sql").build();
        }

        @Bean JdbcTemplate jdbc(DataSource db) {
            return new JdbcTemplate(db);
        }

        @Bean JdbcTransactionManager transactionManager(DataSource db) {
            return new JdbcTransactionManager(db);
        }
    }

    @Autowired StockAlert alert;
    @Autowired JdbcTemplate jdbc;

    @Test
    void injectsConfiguredThreshold() {
        assertEquals(4, alert.threshold());
        assertTrue(alert.shouldAlert(3));
        assertFalse(alert.shouldAlert(4));
    }

    @SpringJUnitConfig(Config.class)
    static class DefaultSettings {}

    @SpringJUnitConfig(Config.class)
    static class SameSettings {}

    @Test
    void sharesContextForMatchingConfiguration() {
        var first = new TestContextManager(DefaultSettings.class)
                .getTestContext().getApplicationContext();
        var second = new TestContextManager(SameSettings.class)
                .getTestContext().getApplicationContext();
        var overridden = new TestContextManager(TestContextTest.class)
                .getTestContext().getApplicationContext();

        assertSame(first, second);
        assertNotSame(first, overridden);
        assertEquals(2, first.getBean(StockAlert.class).threshold());
        assertSame(alert, overridden.getBean(StockAlert.class));
    }

    @Test
    @Transactional
    @Sql(statements = "insert into stock_note(id) values (7)")
    void rollsBackFixtureAndWrite() {
        assertTrue(TestTransaction.isActive());
        assertEquals(1, rowCount());
        jdbc.update("insert into stock_note(id) values (?)", 8);
        assertEquals(2, rowCount());

        assertTrue(TestTransaction.isFlaggedForRollback());
        TestTransaction.end();
        assertEquals(0, rowCount());
    }

    private int rowCount() {
        return jdbc.queryForObject("select count(*) from stock_note", Integer.class);
    }
}
