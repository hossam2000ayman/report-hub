package dev.hossam.reporthub.identity;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.ApiClient;
import dev.hossam.reporthub.TestcontainersConfiguration;
import dev.hossam.reporthub.identity.domain.EmailAddress;
import dev.hossam.reporthub.identity.domain.Role;
import dev.hossam.reporthub.identity.domain.User;
import dev.hossam.reporthub.identity.domain.UserRepository;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

/**
 * Spec F1 §2 "Too many failed attempts" on the real server, and plan decision P-10: the client IP
 * comes from the proxy's X-Forwarded-For entry, never from the part a client can write itself.
 *
 * <p>The limiter lives as long as the Spring context, which test classes share, so every test uses
 * its own fresh emails instead of cleaning up shared state.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class LoginRateLimitTests {

    private static final String PASSWORD = "correct-horse-1";

    @Value("${local.server.port}")
    int port;

    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwordEncoder;

    private String sara;

    @BeforeEach
    void freshUser() {
        sara = newUser();
    }

    private String newUser() {
        String email = "rl-" + UUID.randomUUID() + "@acme.test";
        users.save(
                User.newUser(
                        EmailAddress.of(email),
                        passwordEncoder.encode(PASSWORD),
                        "Rate limit test",
                        Role.VIEWER,
                        Set.of(),
                        Instant.now()));
        return email;
    }

    private static void failFiveTimes(ApiClient client, String email) {
        for (int i = 0; i < 5; i++) {
            assertThat(client.signIn(email, "wrong-password-" + i).status()).isEqualTo(401);
        }
    }

    @Test
    void TOO_MANY_ATTEMPTS_after5Failures() {
        ApiClient api = new ApiClient(port);
        failFiveTimes(api, sara);

        var sixth = api.signIn(sara, PASSWORD); // even the right password

        assertThat(sixth.status()).isEqualTo(429);
        assertThat(sixth.<String>json("$.code")).isEqualTo("TOO_MANY_ATTEMPTS");
        assertThat(sixth.headers().getContentType()).hasToString("application/problem+json");
        long retryAfter = Long.parseLong(sixth.headers().getFirst(HttpHeaders.RETRY_AFTER));
        assertThat(retryAfter).isBetween(1L, 15 * 60L);
        assertThat(sixth.setCookie("SESSION")).isNull();
    }

    @Test
    void TOO_MANY_ATTEMPTS_otherEmailFromSameIpIsNotBlocked() {
        ApiClient api = new ApiClient(port);
        failFiveTimes(api, sara);

        assertThat(api.signIn(newUser(), PASSWORD).status()).isEqualTo(200);
    }

    /**
     * Proves the forwarded IP is really used: the same email from another real client (the entry
     * our proxy adds) is a different key. Without P-10 every request would be 127.0.0.1.
     */
    @Test
    void TOO_MANY_ATTEMPTS_otherRealClientIpIsNotBlocked() {
        failFiveTimes(new ApiClient(port).withHeader("X-Forwarded-For", "203.0.113.9"), sara);

        var fromOtherClient =
                new ApiClient(port)
                        .withHeader("X-Forwarded-For", "203.0.113.10")
                        .signIn(sara, PASSWORD);

        assertThat(fromOtherClient.status()).isEqualTo(200);
    }

    /**
     * An attacker who writes a new random first entry on every try still hits the limit: only the
     * rightmost entry (added by our trusted proxy) counts.
     */
    @Test
    void TOO_MANY_ATTEMPTS_spoofedForwardedForDoesNotReset() {
        for (int i = 0; i < 5; i++) {
            var attempt =
                    new ApiClient(port)
                            .withHeader("X-Forwarded-For", randomIp() + ", 203.0.113.9")
                            .signIn(sara, "wrong-password-" + i);
            assertThat(attempt.status()).isEqualTo(401);
        }

        var sixth =
                new ApiClient(port)
                        .withHeader("X-Forwarded-For", randomIp() + ", 203.0.113.9")
                        .signIn(sara, PASSWORD);

        assertThat(sixth.status()).isEqualTo(429);
    }

    private static String randomIp() {
        var random = java.util.concurrent.ThreadLocalRandom.current();
        return "198.51.100." + random.nextInt(1, 255);
    }
}
