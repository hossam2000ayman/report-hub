package dev.hossam.reporthub.identity.infra;

import dev.hossam.reporthub.identity.domain.EmailAddress;
import dev.hossam.reporthub.identity.domain.User;
import dev.hossam.reporthub.identity.domain.UserRepository;
import java.util.Optional;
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
}
