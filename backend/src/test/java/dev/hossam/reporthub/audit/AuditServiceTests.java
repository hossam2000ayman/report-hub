package dev.hossam.reporthub.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.hossam.reporthub.TestcontainersConfiguration;
import dev.hossam.reporthub.audit.application.AuditService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/** BR-09: who did what, when; written in the same transaction as the change it describes. */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class AuditServiceTests {

    @Autowired AuditService audit;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;

    @BeforeEach
    void clean() {
        jdbc.sql("delete from audit_log").update();
    }

    private int rows() {
        return jdbc.sql("select count(*) from audit_log").query(Integer.class).single();
    }

    @Test
    void BR09_recordWritesOneRowWithJsonDetails() {
        tx.executeWithoutResult(status ->
                audit.record(
                        null,
                        "USER_CREATED",
                        "USER",
                        42L,
                        Map.of("role", "UPLOADER", "siteIds", List.of(3, 5))));

        var row =
                jdbc.sql(
                                "select action, entity_type, entity_id, actor_id,"
                                        + " details->>'role' as role,"
                                        + " jsonb_array_length(details->'siteIds') as sites,"
                                        + " at is not null as has_time"
                                        + " from audit_log")
                        .query()
                        .singleRow();
        assertThat(row)
                .containsEntry("action", "USER_CREATED")
                .containsEntry("entity_type", "USER")
                .containsEntry("entity_id", 42L)
                .containsEntry("role", "UPLOADER")
                .containsEntry("sites", 2)
                .containsEntry("has_time", true);
        assertThat(row.get("actor_id")).isNull(); // the system
    }

    /** Called outside a transaction it could survive a rolled-back change: refuse loudly. */
    @Test
    void BR09_mustRunInsideTheCallersTransaction() {
        assertThatThrownBy(() -> audit.record(null, "USER_CREATED", "USER", 1L, Map.of()))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThat(rows()).isZero();
    }

    @Test
    void BR09_rolledBackTogetherWithTheChange() {
        tx.executeWithoutResult(status -> {
            audit.record(null, "USER_CREATED", "USER", 1L, Map.of());
            status.setRollbackOnly(); // the change it describes failed
        });

        assertThat(rows()).isZero();
    }

    @Test
    void BR09_invalidActionRejected() {
        assertThatThrownBy(() ->
                        tx.executeWithoutResult(
                                status -> audit.record(null, "user created", "USER", 1L, Map.of())))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /** The database keeps the last guard on the action format (V3 check). */
    @Test
    void BR09_databaseRejectsBadActionToo() {
        assertThatThrownBy(() ->
                        jdbc.sql(
                                        "insert into audit_log (action, entity_type)"
                                                + " values ('bad action', 'USER')")
                                .update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
