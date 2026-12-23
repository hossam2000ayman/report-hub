package dev.hossam.reporthub.identity.domain;

import java.util.Optional;

/**
 * What the identity module needs from storage (a "port"). {@code infra.UserRepositoryAdapter}
 * implements it with Spring Data JPA, so domain and application code never see JPA.
 */
public interface UserRepository {

    User save(User user);

    Optional<User> findById(long id);

    Optional<User> findByEmail(EmailAddress email);

    long count();

    /** Display names by user id; unknown ids are absent. */
    java.util.Map<Long, String> displayNames(java.util.Collection<Long> ids);

    /** Page {@code page} (0-based) of {@code size} users in the given order, ties broken by id. */
    UserPage findPage(int page, int size, UserSort sort);
}
