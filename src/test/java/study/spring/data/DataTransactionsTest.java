package study.spring.data;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.*;

class DataTransactionsTest {
    record Stock(String sku, int available) {}

    private AnnotationConfigApplicationContext context;
    private JdbcTemplate jdbc;
    private OrderConfig.OrderService orders;
    private PlatformTransactionManager manager;

    @BeforeEach
    void openDatabase() {
        context = new AnnotationConfigApplicationContext(OrderConfig.class);
        jdbc = context.getBean(JdbcTemplate.class);
        orders = context.getBean(OrderConfig.OrderService.class);
        manager = context.getBean(PlatformTransactionManager.class);
    }

    @AfterEach
    void closeDatabase() {
        context.close();
    }

    @Test
    void boundParametersAndRowMapping() {
        String sku = "artist's pen";
        assertEquals(1, jdbc.update("INSERT INTO stock (sku, available) VALUES (?, ?)", sku, 7));
        JdbcClient client = JdbcClient.create(jdbc);
        Optional<Stock> found = client.sql("SELECT sku, available FROM stock WHERE sku = :sku")
                .param("sku", sku)
                .query((row, number) -> new Stock(row.getString("sku"), row.getInt("available")))
                .optional();
        assertEquals(Optional.of(new Stock(sku, 7)), found);
        assertTrue(client.sql("SELECT available FROM stock WHERE sku = :sku")
                .param("sku", "missing").query(Integer.class).optional().isEmpty());
    }

    @Test
    void translatesDuplicateKeyAndMissingRow() {
        assertThrows(DuplicateKeyException.class, () ->
                jdbc.update("INSERT INTO stock (sku, available) VALUES (?, ?)", "pen", 5));
        assertThrows(EmptyResultDataAccessException.class, () ->
                jdbc.queryForObject("SELECT available FROM stock WHERE sku = ?", Integer.class, "missing"));
        assertEquals(3, availablePens());
    }

    @Test
    void commitAndRuntimeRollback() {
        orders.place(10, 2);
        assertEquals(List.of(10), orderIds());
        assertEquals(1, availablePens());
        assertThrows(IllegalStateException.class, () -> orders.place(11, 2));
        assertEquals(List.of(10), orderIds());
        assertEquals(1, availablePens());
    }

    @Test
    void checkedExceptionRequiresExplicitRollbackRule() {
        assertThrows(OrderConfig.ReviewRequired.class, () -> orders.reviewWithDefaultRule(20));
        assertThrows(OrderConfig.ReviewRequired.class, () -> orders.reviewWithRollbackRule(21));
        assertEquals(List.of(20), orderIds());
    }

    @Test
    void requiredInnerFailureMarksSharedTransaction() {
        assertThrows(UnexpectedRollbackException.class, () -> orders.catchRequiredAuditFailure(30));
        assertTrue(orderIds().isEmpty());
        assertTrue(auditIds().isEmpty());
    }

    @Test
    void requiresNewAuditSurvivesOuterRollback() {
        assertThrows(IllegalStateException.class, () -> orders.failAfterIndependentAudit(31));
        assertTrue(orderIds().isEmpty());
        assertEquals(List.of(31), auditIds());
    }

    @Test
    void nestedFailureRollsBackToSavepoint() {
        orders.catchNestedAuditFailure(32);
        assertEquals(List.of(32), orderIds());
        assertTrue(auditIds().isEmpty());
    }

    @Test
    void templateCanReturnAfterMarkingRollbackOnly() {
        var transaction = new TransactionTemplate(manager);
        String outcome = transaction.execute(status -> {
            jdbc.update("INSERT INTO orders (id, quantity) VALUES (?, ?)", 40, 1);
            status.setRollbackOnly();
            return "needs review";
        });
        assertEquals("needs review", outcome);
        assertTrue(orderIds().isEmpty());
    }

    @Test
    void readCommittedHidesUncommittedRows() {
        var writer = new TransactionTemplate(manager);
        var reader = new TransactionTemplate(manager);
        reader.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        reader.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        writer.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO orders (id, quantity) VALUES (?, ?)", 50, 1);
            assertEquals(List.of(50), orderIds());
            assertEquals(List.of(), reader.execute(read -> orderIds()));
        });
        assertEquals(List.of(50), reader.execute(read -> orderIds()));
    }

    private int availablePens() {
        return jdbc.queryForObject("SELECT available FROM stock WHERE sku = ?", Integer.class, "pen");
    }

    private List<Integer> orderIds() {
        return jdbc.queryForList("SELECT id FROM orders ORDER BY id", Integer.class);
    }

    private List<Integer> auditIds() {
        return jdbc.queryForList("SELECT order_id FROM audit_log ORDER BY order_id", Integer.class);
    }
}
