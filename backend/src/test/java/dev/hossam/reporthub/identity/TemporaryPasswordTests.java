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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

/** Spec F1 §2 "Temporary password" and §3: change it first, then everything else works. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class TemporaryPasswordTests {

    private static final String TEMPORARY = "temporary-pass-1";
    private static final String NEW_PASSWORD = "my-own-password-2";

    @Value("${local.server.port}")
    int port;

    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JdbcClient jdbc;

    private ApiClient omar;

    @BeforeEach
    void omarHasATemporaryPassword() {
        jdbc.sql("delete from spring_session").update();
        jdbc.sql("delete from user_site").update();
        jdbc.sql("delete from app_user").update();
        users.save(
                User.newUser( // newUser = must change password
                        EmailAddress.of("omar@acme.test"),
                        passwordEncoder.encode(TEMPORARY),
                        "Omar",
                        Role.UPLOADER,
                        Set.of(),
                        Instant.now()));
        omar = new ApiClient(port);
        assertThat(omar.signIn("omar@acme.test", TEMPORARY).status()).isEqualTo(200);
    }

    private static String body(String current, String newPassword) {
        return "{\"currentPassword\":\"" + current + "\",\"newPassword\":\"" + newPassword + "\"}";
    }

    @Test
    void US02_temporaryPasswordBlocksOtherEndpoints() {
        assertThat(omar.get("/api/me").<Boolean>json("$.mustChangePassword")).isTrue();

        var other = omar.get("/api/anything-else");

        assertThat(other.status()).isEqualTo(403);
        assertThat(other.<String>json("$.code")).isEqualTo("PASSWORD_CHANGE_REQUIRED");
        assertThat(omar.post("/api/auth/logout", null).status()).isEqualTo(204); // can still leave
    }

    /**
     * Security review: the filter must judge the path Spring MVC routes on (decoded), not the raw
     * URI, or {@code /%61pi/...} (= {@code /api/...}) would slip past it.
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource({"/%61pi/anything-else", "/api/%61nything-else", "/api/me/%70assword"})
    void US02_encodedPathCannotSkipTheBlock(String rawPath) {
        var response = omar.getRaw(rawPath);

        assertThat(response.status()).isEqualTo(403);
        assertThat(response.<String>json("$.code")).isEqualTo("PASSWORD_CHANGE_REQUIRED");
    }

    @Test
    void US02_changingPasswordUnblocks() {
        var change = omar.put("/api/me/password", body(TEMPORARY, NEW_PASSWORD));

        assertThat(change.status()).isEqualTo(204);
        assertThat(omar.get("/api/me").<Boolean>json("$.mustChangePassword")).isFalse();
        assertThat(omar.get("/api/anything-else").status()).isEqualTo(404); // no longer blocked
        assertThat(new ApiClient(port).signIn("omar@acme.test", TEMPORARY).status()).isEqualTo(401);
        assertThat(new ApiClient(port).signIn("omar@acme.test", NEW_PASSWORD).status())
                .isEqualTo(200);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
        // case,                    current,           new,                field,           code
        "wrong current password,    wrong-password-9,  my-own-password-2,  currentPassword, WRONG_PASSWORD",
        "new password too short,    temporary-pass-1,  short-1,            newPassword,     TOO_SHORT",
        "same as current,           temporary-pass-1,  temporary-pass-1,   newPassword,     SAME_AS_CURRENT",
    })
    void US02_invalidPasswordChangeIs400(
            String name, String current, String newPassword, String field, String code) {
        var response = omar.put("/api/me/password", body(current, newPassword));

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.<String>json("$.code")).isEqualTo("VALIDATION_FAILED");
        assertThat(response.<String>json("$.errors[0].column")).isEqualTo(field);
        assertThat(response.<String>json("$.errors[0].code")).isEqualTo(code);
        assertThat(omar.get("/api/me").<Boolean>json("$.mustChangePassword")).isTrue();
    }

    @Test
    void US02_newPasswordOver72BytesIs400TooLong() {
        var response = omar.put("/api/me/password", body(TEMPORARY, "ب".repeat(37))); // 74 bytes

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.<String>json("$.errors[0].column")).isEqualTo("newPassword");
        assertThat(response.<String>json("$.errors[0].code")).isEqualTo("TOO_LONG");
    }

    @Test
    void US02_passwordChangeEndsOtherSessionsOnly() {
        ApiClient omarOnPhone = new ApiClient(port);
        omarOnPhone.signIn("omar@acme.test", TEMPORARY);

        omar.put("/api/me/password", body(TEMPORARY, NEW_PASSWORD));

        assertThat(omar.get("/api/me").status()).isEqualTo(200); // this session stays
        assertThat(omarOnPhone.get("/api/me").status()).isEqualTo(401); // the other one ended
    }

    @Test
    void CSRF_passwordChangeWithoutTokenIs403() {
        var response = omar.putWithoutCsrf("/api/me/password", body(TEMPORARY, NEW_PASSWORD));

        assertThat(response.status()).isEqualTo(403);
        assertThat(response.<String>json("$.code")).isEqualTo("CSRF_INVALID");
    }
}
