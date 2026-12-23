package dev.hossam.reporthub.shared.web;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.ApiClient;
import dev.hossam.reporthub.TestDatabase;
import dev.hossam.reporthub.TestcontainersConfiguration;
import dev.hossam.reporthub.identity.domain.EmailAddress;
import dev.hossam.reporthub.identity.domain.Role;
import dev.hossam.reporthub.identity.domain.User;
import dev.hossam.reporthub.identity.domain.UserRepository;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

/**
 * D1 security review: on Render the real client address is hidden behind proxies the docs don't
 * describe. An admin calls this once per deployment from two networks to see what the login rate
 * limit would use, then narrows the trusted proxies (threat model, spoofing). Own request only.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class ClientAddressTests {

    private static final String PASSWORD = "correct-horse-1";

    @Value("${local.server.port}")
    int port;

    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JdbcClient jdbc;

    @BeforeEach
    void anAdmin() {
        TestDatabase.deleteUsers(jdbc);
        users.save(
                new User(
                        null,
                        EmailAddress.of("admin@acme.test"),
                        passwordEncoder.encode(PASSWORD),
                        "Admin",
                        Role.ADMIN,
                        true,
                        false,
                        Set.of(),
                        Instant.now()));
    }

    private ApiClient admin(ApiClient api) {
        assertThat(api.signIn("admin@acme.test", PASSWORD).status()).isEqualTo(200);
        return api;
    }

    @Test
    void D1_showsTheAddressTheRateLimitWouldUse() {
        // the test's loopback "proxy" is trusted, so the rightmost forwarded entry is the client
        var response =
                admin(
                                new ApiClient(port)
                                        .withHeader("X-Forwarded-For", "198.51.100.1, 203.0.113.7"))
                        .get("/api/diagnostics/client-address");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.<String>json("$.resolvedAddress")).isEqualTo("203.0.113.7");
        assertThat(response.<String>json("$.forwardedFor")).isEqualTo("198.51.100.1");
        assertThat(response.headers().getCacheControl()).isEqualTo("no-store");
    }

    @Test
    void D1_echoesTheEdgeHeadersSoTheyCanBeCompared() {
        var response =
                admin(
                                new ApiClient(port)
                                        .withHeader("CF-Connecting-IP", "203.0.113.8")
                                        .withHeader("True-Client-IP", "203.0.113.9"))
                        .get("/api/diagnostics/client-address");

        assertThat(response.<String>json("$.resolvedAddress")).isIn("127.0.0.1", "0:0:0:0:0:0:0:1");
        assertThat(response.<String>json("$.cfConnectingIp")).isEqualTo("203.0.113.8");
        assertThat(response.<String>json("$.trueClientIp")).isEqualTo("203.0.113.9");
    }
}
