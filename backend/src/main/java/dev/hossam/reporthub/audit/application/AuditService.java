package dev.hossam.reporthub.audit.application;

import dev.hossam.reporthub.audit.domain.AuditEntry;
import dev.hossam.reporthub.audit.domain.AuditLog;
import java.time.Clock;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records who did what (BR-09). Other modules call it from their use cases, inside their own
 * transaction, so the entry and the change it describes are saved or rolled back together.
 */
@Service
public class AuditService {

    private final AuditLog auditLog;
    private final Clock clock;

    public AuditService(AuditLog auditLog, Clock clock) {
        this.auditLog = auditLog;
        this.clock = clock;
    }

    /**
     * {@code MANDATORY}: there must already be a transaction. Called outside one, the entry could
     * be saved for a change that then fails, so Spring refuses with {@code
     * IllegalTransactionStateException} instead.
     *
     * @param actorId the signed-in user; null = the system
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(
            Long actorId, String action, String entityType, Long entityId, Map<String, ?> details) {
        auditLog.append(
                new AuditEntry(clock.instant(), actorId, action, entityType, entityId, details));
    }
}
