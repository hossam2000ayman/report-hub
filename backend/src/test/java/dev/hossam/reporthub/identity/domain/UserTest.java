package dev.hossam.reporthub.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.Test;

class UserTest {

    private static final Instant NOW = Instant.parse("2026-12-18T08:00:00Z");

    @Test
    void US01_adminHasNoSiteList() {
        User admin =
                User.newUser(
                        EmailAddress.of("admin@acme.test"),
                        "hash",
                        "Admin",
                        Role.ADMIN,
                        Set.of(1L, 2L),
                        NOW);

        assertThat(admin.siteIds()).isEmpty(); // BR-05: admins see all sites
    }

    @Test
    void US01_uploaderKeepsAssignedSites() {
        User sara =
                User.newUser(
                        EmailAddress.of("sara@acme.test"),
                        "hash",
                        "Sara",
                        Role.UPLOADER,
                        Set.of(3L),
                        NOW);

        assertThat(sara.siteIds()).containsExactly(3L);
    }

    @Test
    void US01_newUserMustChangePassword() {
        User omar =
                User.newUser(
                        EmailAddress.of("omar@acme.test"),
                        "hash",
                        "Omar",
                        Role.VIEWER,
                        Set.of(),
                        NOW);

        assertThat(omar.mustChangePassword()).isTrue();
        assertThat(omar.active()).isTrue();
        assertThat(omar.id()).isNull();
        assertThat(omar.createdAt()).isEqualTo(NOW);
    }
}
