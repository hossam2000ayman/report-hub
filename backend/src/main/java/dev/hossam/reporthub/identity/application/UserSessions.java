package dev.hossam.reporthub.identity.application;

/**
 * Ends a user's sessions (a "port"; {@code infra} implements it with Spring Session). Used when a
 * password changes now, and when an admin deactivates a user or changes their access in F1.3
 * (BR-14, D-7).
 */
public interface UserSessions {

    /** Deletes every session of the user except {@code keepSessionId} (may be null: end all). */
    void endAllExcept(long userId, String keepSessionId);
}
