package dev.hossam.reporthub.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.hossam.reporthub.TestcontainersConfiguration;
import dev.hossam.reporthub.identity.domain.EmailAddress;
import dev.hossam.reporthub.identity.domain.Role;
import dev.hossam.reporthub.identity.domain.User;
import dev.hossam.reporthub.identity.domain.UserRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/** The domain port backed by JPA, on a real PostgreSQL (never a mocked repository). */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class UserRepositoryTests {

    private static final Instant NOW = Instant.parse("2026-12-18T08:00:00Z");

    @Autowired UserRepository users;
    @Autowired JdbcClient jdbc;

    @Test
    void US01_savesAndLoadsUserWithSites() {
        long w3 = insertSite("W03");
        long w5 = insertSite("W05");

        User saved = users.save(uploader("sara@acme.test", Set.of(w3, w5)));

        User loaded = users.findById(saved.id()).orElseThrow();
        assertThat(loaded.email().value()).isEqualTo("sara@acme.test");
        assertThat(loaded.role()).isEqualTo(Role.UPLOADER);
        assertThat(loaded.siteIds()).containsExactlyInAnyOrder(w3, w5);
        assertThat(loaded.mustChangePassword()).isTrue();
        assertThat(loaded.createdAt()).isEqualTo(NOW.truncatedTo(ChronoUnit.MICROS));
    }

    @Test
    void US01_findsByNormalizedEmail() {
        users.save(uploader("sara@acme.test", Set.of()));

        assertThat(users.findByEmail(EmailAddress.of(" SARA@acme.TEST"))).isPresent();
        assertThat(users.count()).isEqualTo(1);
    }

    @Test
    void US01_duplicateEmailRejected() {
        users.save(uploader("omar@acme.test", Set.of()));

        assertThatThrownBy(() -> users.save(uploader("OMAR@acme.test", Set.of())))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private static User uploader(String email, Set<Long> sites) {
        return User.newUser(EmailAddress.of(email), "hash", "Sara", Role.UPLOADER, sites, NOW);
    }

    private long insertSite(String code) {
        return jdbc.sql("insert into site (code, name_en, name_ar) values (?, ?, ?) returning id")
                .params(code, "Warehouse " + code, "مستودع " + code)
                .query(Long.class)
                .single();
    }
}
