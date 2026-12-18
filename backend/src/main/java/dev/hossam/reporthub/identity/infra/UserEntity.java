package dev.hossam.reporthub.identity.infra;

import dev.hossam.reporthub.identity.domain.EmailAddress;
import dev.hossam.reporthub.identity.domain.Role;
import dev.hossam.reporthub.identity.domain.User;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import org.hibernate.annotations.BatchSize;

/** JPA mapping of {@link User} to {@code app_user} + {@code user_site} (decision P-1). */
@Entity
@Table(name = "app_user")
class UserEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String email;
    private String passwordHash;
    private String displayName;

    @Enumerated(EnumType.STRING)
    private Role role;

    private boolean active;
    private boolean mustChangePassword;

    // A user has at most a few sites, and every use of a user needs them: load them eagerly.
    // BatchSize: a page of users loads all their sites in one query, not one query per user.
    @ElementCollection(fetch = FetchType.EAGER)
    @BatchSize(size = 100)
    @CollectionTable(name = "user_site", joinColumns = @JoinColumn(name = "user_id"))
    @Column(name = "site_id")
    private Set<Long> siteIds = new HashSet<>();

    private Instant createdAt;

    protected UserEntity() {} // for JPA

    static UserEntity from(User user) {
        UserEntity entity = new UserEntity();
        entity.id = user.id();
        entity.email = user.email().value();
        entity.passwordHash = user.passwordHash();
        entity.displayName = user.displayName();
        entity.role = user.role();
        entity.active = user.active();
        entity.mustChangePassword = user.mustChangePassword();
        entity.siteIds = new HashSet<>(user.siteIds());
        entity.createdAt = user.createdAt();
        return entity;
    }

    User toDomain() {
        return new User(
                id,
                new EmailAddress(email),
                passwordHash,
                displayName,
                role,
                active,
                mustChangePassword,
                siteIds,
                createdAt);
    }
}
