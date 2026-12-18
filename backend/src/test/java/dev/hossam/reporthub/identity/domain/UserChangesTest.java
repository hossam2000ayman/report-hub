package dev.hossam.reporthub.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** BR-09 audit details and D-7 "do the user's sessions have to end?". */
class UserChangesTest {

    private static final User OMAR =
            new User(
                    7L,
                    EmailAddress.of("omar@acme.test"),
                    "hash",
                    "Omar",
                    Role.UPLOADER,
                    true,
                    false,
                    Set.of(3L),
                    Instant.parse("2026-12-01T00:00:00Z"));

    @Test
    void US16_noChangeIsEmpty() {
        UserChanges changes =
                UserChanges.between(OMAR, OMAR.withAccess("Omar", Role.UPLOADER, Set.of(3L), true));

        assertThat(changes.isEmpty()).isTrue();
        assertThat(changes.endsSessions()).isFalse();
    }

    @Test
    void D7_nameOnlyChangeKeepsSessions() {
        UserChanges changes =
                UserChanges.between(
                        OMAR, OMAR.withAccess("Omar Ali", Role.UPLOADER, Set.of(3L), true));

        assertThat(changes.endsSessions()).isFalse();
        assertThat(changes.asAuditDetails())
                .isEqualTo(Map.of("displayName", Map.of("old", "Omar", "new", "Omar Ali")));
    }

    @Test
    void D7_roleSitesOrActiveChangeEndsSessions() {
        assertThat(
                        UserChanges.between(
                                        OMAR,
                                        OMAR.withAccess("Omar", Role.VIEWER, Set.of(3L), true))
                                .endsSessions())
                .isTrue();
        assertThat(
                        UserChanges.between(
                                        OMAR,
                                        OMAR.withAccess("Omar", Role.UPLOADER, Set.of(5L), true))
                                .endsSessions())
                .isTrue();
        assertThat(
                        UserChanges.between(
                                        OMAR,
                                        OMAR.withAccess("Omar", Role.UPLOADER, Set.of(3L), false))
                                .endsSessions())
                .isTrue();
    }

    @Test
    void BR09_sitesAreSortedListsInTheAuditDetails() {
        UserChanges changes =
                UserChanges.between(
                        OMAR, OMAR.withAccess("Omar", Role.UPLOADER, Set.of(9L, 4L), true));

        assertThat(changes.asAuditDetails())
                .isEqualTo(Map.of("siteIds", Map.of("old", List.of(3L), "new", List.of(4L, 9L))));
    }

    @Test
    void US01_becomingAdminClearsSites() {
        User admin = OMAR.withAccess("Omar", Role.ADMIN, Set.of(3L), true);

        assertThat(admin.siteIds()).isEmpty(); // admins see all (BR-05)
    }

    @Test
    void US16_temporaryPasswordMustBeChanged() {
        User reset = OMAR.withTemporaryPassword("new-hash");

        assertThat(reset.passwordHash()).isEqualTo("new-hash");
        assertThat(reset.mustChangePassword()).isTrue();
    }
}
