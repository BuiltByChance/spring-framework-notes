package study.spring.data;

import javax.sql.DataSource;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Configuration(proxyBeanMethods = false)
@EnableTransactionManagement
class OrderConfig {
    @Bean(destroyMethod = "shutdown")
    EmbeddedDatabase dataSource() {
        return new EmbeddedDatabaseBuilder()
                .generateUniqueName(true)
                .setType(EmbeddedDatabaseType.H2)
                .addScript("classpath:data/orders.sql")
                .build();
    }

    @Bean JdbcTemplate jdbc(DataSource dataSource) {
        return new JdbcTemplate(dataSource);
    }

    @Bean JdbcTransactionManager transactionManager(DataSource dataSource) {
        return new JdbcTransactionManager(dataSource);
    }

    @Bean AuditService audit(JdbcTemplate jdbc) {
        return new AuditService(jdbc);
    }

    @Bean OrderService orders(JdbcTemplate jdbc, AuditService audit) {
        return new OrderService(jdbc, audit);
    }

    static class ReviewRequired extends Exception {}
    static class AuditRejected extends RuntimeException {}

    static class OrderService {
        private final JdbcTemplate jdbc;
        private final AuditService audit;

        OrderService(JdbcTemplate jdbc, AuditService audit) {
            this.jdbc = jdbc;
            this.audit = audit;
        }

        @Transactional
        public void place(int id, int quantity) {
            if (quantity <= 0) {
                throw new IllegalArgumentException("Quantity must be positive");
            }
            insertOrder(id, quantity);
            int updated = jdbc.update("""
                    UPDATE stock SET available = available - ?
                    WHERE sku = 'pen' AND available >= ?
                    """, quantity, quantity);
            if (updated == 0) {
                throw new IllegalStateException("Insufficient stock");
            }
        }

        @Transactional
        public void reviewWithDefaultRule(int id) throws ReviewRequired {
            insertOrder(id, 1);
            throw new ReviewRequired();
        }

        @Transactional(rollbackFor = ReviewRequired.class)
        public void reviewWithRollbackRule(int id) throws ReviewRequired {
            insertOrder(id, 1);
            throw new ReviewRequired();
        }

        @Transactional
        public void catchRequiredAuditFailure(int id) {
            insertOrder(id, 1);
            try {
                audit.failingRequired(id);
            } catch (AuditRejected ignored) {
                // The caller can recover in Java, but the shared transaction is rollback-only.
            }
        }

        @Transactional
        public void failAfterIndependentAudit(int id) {
            insertOrder(id, 1);
            audit.independent(id);
            throw new IllegalStateException("Cancel order after audit");
        }

        @Transactional
        public void catchNestedAuditFailure(int id) {
            insertOrder(id, 1);
            try {
                audit.failingNested(id);
            } catch (AuditRejected ignored) {
                // The inner interceptor has already rolled back to its JDBC savepoint.
            }
        }

        private void insertOrder(int id, int quantity) {
            jdbc.update("INSERT INTO orders (id, quantity) VALUES (?, ?)", id, quantity);
        }
    }

    static class AuditService {
        private final JdbcTemplate jdbc;

        AuditService(JdbcTemplate jdbc) {
            this.jdbc = jdbc;
        }

        @Transactional(propagation = Propagation.REQUIRED)
        public void failingRequired(int id) {
            write(id);
            throw new AuditRejected();
        }

        @Transactional(propagation = Propagation.REQUIRES_NEW)
        public void independent(int id) {
            write(id);
        }

        @Transactional(propagation = Propagation.NESTED)
        public void failingNested(int id) {
            write(id);
            throw new AuditRejected();
        }

        private void write(int id) {
            jdbc.update("INSERT INTO audit_log (order_id) VALUES (?)", id);
        }
    }
}
