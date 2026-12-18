package dev.hossam.reporthub.audit.infra;

import dev.hossam.reporthub.audit.domain.AuditEntry;
import dev.hossam.reporthub.audit.domain.AuditLog;
import java.sql.Timestamp;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/** Appends entries with plain SQL; details are stored as JSONB (Spring Boot's Jackson 3 mapper). */
@Repository
class JdbcAuditLog implements AuditLog {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    JdbcAuditLog(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public void append(AuditEntry entry) {
        jdbc.sql(
                        """
                        insert into audit_log (at, actor_id, action, entity_type, entity_id, details)
                        values (:at, :actorId, :action, :entityType, :entityId, cast(:details as jsonb))
                        """)
                .param("at", Timestamp.from(entry.at()))
                .param("actorId", entry.actorId())
                .param("action", entry.action())
                .param("entityType", entry.entityType())
                .param("entityId", entry.entityId())
                .param("details", json.writeValueAsString(entry.details()))
                .update();
    }
}
