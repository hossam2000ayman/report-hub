package dev.hossam.reporthub.identity;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.ApiClient;
import dev.hossam.reporthub.MutableClock;
import dev.hossam.reporthub.TestcontainersConfiguration;
import dev.hossam.reporthub.identity.domain.EmailAddress;
import dev.hossam.reporthub.identity.domain.Role;
import dev.hossam.reporthub.identity.domain.User;
import dev.hossam.reporthub.identity.domain.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

/** How a session ends: sign-out, or 8 hours after sign-in (US-02, D-4). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import({TestcontainersConfiguration.class, SessionEndTests.FixedClock.class})
class SessionEndTests {

    private static final String PASSWORD = "correct-horse-1";
    private static final Instant MORNING = Instant.parse("2026-12-18T06:00:00Z"); // 08:00 Cairo

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(MORNING);
        }
    }

    @Value("${local.server.port}")
    int port;

    @Autowired MutableClock clock;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JdbcClient jdbc;

    private ApiClient api;

    @BeforeEach
    void signInSara() {
        clock.set(MORNING);
        jdbc.sql("delete from spring_session").update();
        jdbc.sql("delete from user_site").update();
        jdbc.sql("delete from app_user").update();
        users.save(
                User.newUser(
                        EmailAddress.of("sara@acme.test"),
                        passwordEncoder.encode(PASSWORD),
                        "Sara",
                        Role.VIEWER,
                        Set.of(),
                        MORNING));
        api = new ApiClient(port);
    }

    private long sessionRows() {
        return jdbc.sql("select count(*) from spring_session").query(Long.class).single();
    }

    @Test
    void US02_sessionEndsAfter8Hours() {
        api.signIn("sara@acme.test", PASSWORD);

        clock.advance(Duration.ofHours(7).plusMinutes(59)); // 15:59
        assertThat(api.get("/api/me").status()).isEqualTo(200);

        clock.advance(Duration.ofMinutes(2)); // 16:01
        var response = api.get("/api/me");
        assertThat(response.status()).isEqualTo(401);
        assertThat(response.<String>json("$.code")).isEqualTo("NOT_AUTHENTICATED");
        assertThat(sessionRows()).isZero(); // the expired session is deleted, not just refused
    }

    /** Anonymous calls (bots included) must not fill the session table. */
    @Test
    void US02_anonymousRequestCreatesNoSession() {
        assertThat(api.get("/api/me").status()).isEqualTo(401);
        assertThat(api.get("/api/users").status()).isEqualTo(401);

        assertThat(sessionRows()).isZero();
    }

    @Test
    void US02_signOutDeletesSession() {
        api.signIn("sara@acme.test", PASSWORD);
        assertThat(sessionRows()).isEqualTo(1);

        var response = api.post("/api/auth/logout", null);

        assertThat(response.status()).isEqualTo(204);
        assertThat(sessionRows()).isZero();
        assertThat(api.get("/api/me").status()).isEqualTo(401);
    }

    @Test
    void US02_signOutWithoutSessionIs204() {
        api.get("/api/me"); // CSRF token only, no session

        assertThat(api.post("/api/auth/logout", null).status()).isEqualTo(204);
    }

    @Test
    void CSRF_logoutWithoutTokenIs403() {
        api.signIn("sara@acme.test", PASSWORD);

        var response = api.postWithoutCsrf("/api/auth/logout", null);

        assertThat(response.status()).isEqualTo(403);
        assertThat(response.<String>json("$.code")).isEqualTo("CSRF_INVALID");
        assertThat(sessionRows()).isEqualTo(1); // still signed in
    }
}
