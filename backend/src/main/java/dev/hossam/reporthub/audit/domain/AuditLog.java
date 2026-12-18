package dev.hossam.reporthub.audit.domain;

/** Storage for audit entries (a "port"); {@code infra.JdbcAuditLog} writes them to PostgreSQL. */
public interface AuditLog {

    void append(AuditEntry entry);
}
