package dev.hossam.reporthub.identity.infra;

import dev.hossam.reporthub.identity.application.UserSessions;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Component;

/**
 * Finds a user's sessions by the index set at sign-in (the user id, decision P-5) and deletes them,
 * with Spring Session's documented API ({@code findByPrincipalName} + {@code deleteById}).
 */
@Component
class SpringSessionUserSessions implements UserSessions {

    private final FindByIndexNameSessionRepository<? extends Session> repository;

    SpringSessionUserSessions(FindByIndexNameSessionRepository<? extends Session> repository) {
        this.repository = repository;
    }

    @Override
    public void endAllExcept(long userId, String keepSessionId) {
        repository.findByPrincipalName(String.valueOf(userId)).keySet().stream()
                .filter(sessionId -> !sessionId.equals(keepSessionId))
                .forEach(repository::deleteById);
    }
}
