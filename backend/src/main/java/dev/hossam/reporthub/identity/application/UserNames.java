package dev.hossam.reporthub.identity.application;

import dev.hossam.reporthub.identity.domain.UserRepository;
import java.util.Collection;
import java.util.Map;
import org.springframework.modulith.NamedInterface;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Display names for other modules (upload history shows who uploaded, US-08), so no module reads
 * the identity tables itself (ADR-001). Exposed on its own: the rest of identity stays internal.
 */
@Service
@NamedInterface("names")
public class UserNames {

    private final UserRepository users;

    public UserNames(UserRepository users) {
        this.users = users;
    }

    /** Names by user id; unknown ids are absent. */
    @Transactional(readOnly = true)
    public Map<Long, String> of(Collection<Long> userIds) {
        return users.displayNames(userIds);
    }
}
