package dev.hossam.reporthub.identity.application;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Ends a user's sessions only once the change that requires it has committed (BR-14). Ending them
 * earlier would leave a gap: a sign-in in between still sees the old password or access and would
 * keep a session nobody ends.
 */
final class SessionEnding {

    private SessionEnding() {}

    static void afterCommit(UserSessions sessions, long userId) {
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        sessions.endAllExcept(userId, null);
                    }
                });
    }
}
