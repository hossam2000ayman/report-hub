package dev.hossam.reporthub.identity.application;

import dev.hossam.reporthub.identity.domain.Role;
import dev.hossam.reporthub.identity.domain.User;
import dev.hossam.reporthub.shared.security.SignedInUser;
import java.io.Serial;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/**
 * The signed-in user, as Spring Security and the session see it.
 *
 * <p>Spring Session JDBC stores it as bytes in {@code spring_session_attributes}, so the {@code
 * serialVersionUID} is fixed: change it only on purpose, knowing that it signs everyone out. Role
 * and sites are a snapshot; a change to them ends the user's sessions (D-7), so it never goes
 * stale.
 */
public final class SessionUser implements SignedInUser, UserDetails, CredentialsContainer {

    @Serial private static final long serialVersionUID = 1L;

    private final long id;
    private final String email;
    private final String displayName;
    private final Role role;
    private final TreeSet<Long> siteIds; // sorted: stable API output
    private final boolean mustChangePassword;
    private final boolean active;
    private String passwordHash; // erased right after sign-in (CredentialsContainer)

    private SessionUser(User user) {
        this.id = user.id();
        this.email = user.email().value();
        this.displayName = user.displayName();
        this.role = user.role();
        this.siteIds = new TreeSet<>(user.siteIds());
        this.mustChangePassword = user.mustChangePassword();
        this.active = user.active();
        this.passwordHash = user.passwordHash();
    }

    public static SessionUser from(User user) {
        return new SessionUser(user);
    }

    @Override
    public long id() {
        return id;
    }

    public String email() {
        return email;
    }

    public String displayName() {
        return displayName;
    }

    public Role role() {
        return role;
    }

    @Override
    public Set<Long> siteIds() {
        return Set.copyOf(siteIds);
    }

    @Override
    public String roleName() {
        return role.name();
    }

    public List<Long> sortedSiteIds() {
        return List.copyOf(siteIds);
    }

    @Override
    public boolean mustChangePassword() {
        return mustChangePassword;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role.name()));
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return email;
    }

    /** Deactivated users can't sign in (BR-14); Spring reports it as bad credentials. */
    @Override
    public boolean isEnabled() {
        return active;
    }

    @Override
    public void eraseCredentials() {
        passwordHash = null;
    }

    @Override
    public String toString() {
        return "SessionUser[id=" + id + ", role=" + role + "]";
    }
}
