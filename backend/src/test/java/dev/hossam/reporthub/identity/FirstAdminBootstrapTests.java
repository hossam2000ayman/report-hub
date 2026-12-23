package dev.hossam.reporthub.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.hossam.reporthub.TestcontainersConfiguration;
import dev.hossam.reporthub.audit.application.AuditService;
import dev.hossam.reporthub.identity.application.BootstrapAdminProperties;
import dev.hossam.reporthub.identity.application.FirstAdminBootstrap;
import dev.hossam.reporthub.identity.domain.EmailAddress;
import dev.hossam.reporthub.identity.domain.Role;
import dev.hossam.reporthub.identity.domain.User;
import dev.hossam.reporthub.identity.domain.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/** Decision D-2: the first admin comes from ADMIN_EMAIL + ADMIN_INITIAL_PASSWORD, once. */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
@ExtendWith(OutputCaptureExtension.class)
class FirstAdminBootstrapTests {

    private static final String PASSWORD = "Initial-Pass-2026";
    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-12-18T08:00:00Z"), ZoneOffset.UTC);

    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired AuditService audit;
    @Autowired JdbcClient jdbc;

    private void runWith(String email, String password) {
        new FirstAdminBootstrap(
                        users,
                        passwordEncoder,
                        CLOCK,
                        new BootstrapAdminProperties(email, password),
                        audit)
                .run(null);
    }

    @Test
    void D2_createsFirstAdminWhenNoUsers() {
        runWith(" Admin@ACME.test ", PASSWORD);

        User admin = users.findByEmail(EmailAddress.of("admin@acme.test")).orElseThrow();
        assertThat(admin.role()).isEqualTo(Role.ADMIN);
        assertThat(admin.active()).isTrue();
        assertThat(users.count()).isEqualTo(1);
    }

    @Test
    void D2_passwordIsHashedAndMustBeChanged() {
        runWith("admin@acme.test", PASSWORD);

        User admin = users.findByEmail(EmailAddress.of("admin@acme.test")).orElseThrow();
        assertThat(admin.passwordHash()).isNotEqualTo(PASSWORD).startsWith("$2a$10$");
        assertThat(passwordEncoder.matches(PASSWORD, admin.passwordHash())).isTrue();
        assertThat(admin.mustChangePassword()).isTrue();
    }

    /** BR-09: the first admin is a user change too; the actor is the system (null). */
    @Test
    void BR09_firstAdminCreationIsAudited() {
        jdbc.sql("delete from audit_log").update(); // rolled back with the test transaction
        runWith("admin@acme.test", PASSWORD);

        var entry =
                jdbc.sql(
                                "select action, entity_type, actor_id, details::text as details"
                                        + " from audit_log")
                        .query()
                        .singleRow();
        assertThat(entry)
                .containsEntry("action", "USER_CREATED")
                .containsEntry("entity_type", "USER");
        assertThat(entry.get("actor_id")).isNull();
        assertThat((String) entry.get("details")).contains("ADMIN").doesNotContain(PASSWORD);
    }

    @Test
    void D2_doesNothingWhenUsersExist() {
        users.save(
                User.newUser(
                        EmailAddress.of("sara@acme.test"),
                        "hash",
                        "Sara",
                        Role.UPLOADER,
                        Set.of(),
                        CLOCK.instant()));

        runWith("admin@acme.test", PASSWORD);

        assertThat(users.count()).isEqualTo(1);
        assertThat(users.findByEmail(EmailAddress.of("admin@acme.test"))).isEmpty();
    }

    @Test
    void D2_warnsWhenVariablesMissing(CapturedOutput output) {
        runWith("", null);

        assertThat(users.count()).isZero();
        assertThat(output).contains("No users yet").contains("ADMIN_EMAIL");
    }

    @Test
    void D2_weakInitialPasswordStopsStartup() {
        assertThatThrownBy(() -> runWith("admin@acme.test", "short"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ADMIN_INITIAL_PASSWORD")
                .hasMessageNotContaining("short");
        assertThat(users.count()).isZero();
    }

    @Test
    void NFR04_passwordNeverLogged(CapturedOutput output) {
        runWith("admin@acme.test", PASSWORD);

        assertThat(output).contains("Initial admin created for admin@acme.test");
        assertThat(output).doesNotContain(PASSWORD);
    }

    @Test
    void NFR04_propertiesToStringHidesPassword() {
        assertThat(new BootstrapAdminProperties("admin@acme.test", PASSWORD).toString())
                .doesNotContain(PASSWORD);
    }
}
