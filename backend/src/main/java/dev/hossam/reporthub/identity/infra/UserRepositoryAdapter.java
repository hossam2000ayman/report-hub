package dev.hossam.reporthub.identity.infra;

import dev.hossam.reporthub.identity.domain.EmailAddress;
import dev.hossam.reporthub.identity.domain.User;
import dev.hossam.reporthub.identity.domain.UserPage;
import dev.hossam.reporthub.identity.domain.UserRepository;
import dev.hossam.reporthub.identity.domain.UserSort;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;

/** Implements the domain port with JPA (ports and adapters). */
@Repository
class UserRepositoryAdapter implements UserRepository {

    private final JpaUserRepository jpa;

    UserRepositoryAdapter(JpaUserRepository jpa) {
        this.jpa = jpa;
    }

    /**
     * Flushes at once, so a duplicate email fails here (as a DataIntegrityViolationException) and
     * not later at commit time, where F1.3 couldn't turn it into a clean 409 DUPLICATE.
     */
    @Override
    public User save(User user) {
        return jpa.saveAndFlush(UserEntity.from(user)).toDomain();
    }

    @Override
    public Optional<User> findById(long id) {
        return jpa.findById(id).map(UserEntity::toDomain);
    }

    @Override
    public Optional<User> findByEmail(EmailAddress email) {
        return jpa.findByEmail(email.value()).map(UserEntity::toDomain);
    }

    @Override
    public long count() {
        return jpa.count();
    }

    @Override
    public java.util.Map<Long, String> displayNames(java.util.Collection<Long> ids) {
        java.util.Map<Long, String> names = new java.util.HashMap<>();
        if (!ids.isEmpty()) {
            jpa.findAllById(ids)
                    .forEach(e -> names.put(e.toDomain().id(), e.toDomain().displayName()));
        }
        return names;
    }

    @Override
    public UserPage findPage(int page, int size, UserSort sort) {
        Sort.Direction direction = sort.ascending() ? Sort.Direction.ASC : Sort.Direction.DESC;
        // The id tie-breaker keeps pages stable when several users share a name.
        Sort order = Sort.by(direction, property(sort.field())).and(Sort.by("id"));
        Page<UserEntity> result = jpa.findAll(PageRequest.of(page, size, order));
        return new UserPage(
                result.getContent().stream().map(UserEntity::toDomain).toList(),
                result.getTotalElements());
    }

    /** Domain sort field → entity property (never a client string). */
    private static String property(UserSort.Field field) {
        return switch (field) {
            case DISPLAY_NAME -> "displayName";
            case EMAIL -> "email";
            case CREATED_AT -> "createdAt";
        };
    }
}
