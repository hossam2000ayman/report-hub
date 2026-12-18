package dev.hossam.reporthub.identity;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.ApiClient;
import dev.hossam.reporthub.TestcontainersConfiguration;
import dev.hossam.reporthub.identity.domain.EmailAddress;
import dev.hossam.reporthub.identity.domain.Role;
import dev.hossam.reporthub.identity.domain.User;
import dev.hossam.reporthub.identity.domain.UserRepository;
import java.time.Instant;
import java.util.List;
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

/** US-02 sign-in on the real server, with sessions in PostgreSQL (ADR-003). Spec F1 §2. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class SignInTests {

    private static final String PASSWORD = "correct-horse-1";

    @Value("${local.server.port}")
    int port;

    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JdbcClient jdbc;

    private ApiClient api;
    private long w3;

    @BeforeEach
    void cleanDatabase() {
        jdbc.sql("delete from spring_session").update();
        jdbc.sql("delete from user_site").update();
        jdbc.sql("delete from app_user").update();
        jdbc.sql("delete from site").update();
        w3 =
                jdbc.sql(
                                "insert into site (code, name_en, name_ar) values ('W03',"
                                        + " 'Warehouse 03', 'مستودع 03') returning id")
                        .query(Long.class)
                        .single();
        api = new ApiClient(port);
    }

    private User createUser(String email, boolean active) {
        User user =
                users.save(
                        User.newUser(
                                EmailAddress.of(email),
                                passwordEncoder.encode(PASSWORD),
                                "Sara",
                                Role.UPLOADER,
                                Set.of(w3),
                                Instant.now()));
        if (!active) {
            user =
                    users.save(
                            new User(
                                    user.id(),
                                    user.email(),
                                    user.passwordHash(),
                                    user.displayName(),
                                    user.role(),
                                    false,
                                    user.mustChangePassword(),
                                    user.siteIds(),
                                    user.createdAt()));
        }
        return user;
    }

    @Test
    void US02_signInReturnsMeAndSetsSessionCookie() {
        User sara = createUser("sara@acme.test", true);

        var response = api.signIn("sara@acme.test", PASSWORD);

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.<Integer>json("$.id")).isEqualTo(sara.id().intValue());
        assertThat(response.<String>json("$.email")).isEqualTo("sara@acme.test");
        assertThat(response.<String>json("$.role")).isEqualTo("UPLOADER");
        assertThat(response.<Boolean>json("$.mustChangePassword")).isTrue();
        assertThat(response.<List<Integer>>json("$.siteIds")).containsExactly((int) w3);
        assertThat(response.setCookie("SESSION")).contains("HttpOnly").contains("SameSite=Lax");
    }

    @Test
    void US02_emailIsNotCaseSensitive() {
        createUser("sara@acme.test", true);

        assertThat(api.signIn("Sara@ACME.test ", PASSWORD).status()).isEqualTo(200);
    }

    /** Same answer for every failure, so nobody can find out which emails have accounts. */
    @ParameterizedTest
    @CsvSource({
        "sara@acme.test, wrong-password-1", // wrong password
        "nobody@acme.test, correct-horse-1", // unknown email
        "omar@acme.test, correct-horse-1" // deactivated user (BR-14)
    })
    void US02_sameErrorForUnknownEmailWrongPasswordInactive(String email, String password) {
        createUser("sara@acme.test", true);
        createUser("omar@acme.test", false);

        var response = api.signIn(email, password);

        assertThat(response.status()).isEqualTo(401);
        assertThat(response.<String>json("$.code")).isEqualTo("BAD_CREDENTIALS");
        assertThat(response.<String>json("$.detail")).isEqualTo("Email or password is incorrect.");
        assertThat(response.setCookie("SESSION")).isNull();
    }

    @Test
    void US02_over72BytePasswordIsBadCredentialsNot500() {
        createUser("sara@acme.test", true);

        var response = api.signIn("sara@acme.test", "ب".repeat(37)); // 74 bytes

        assertThat(response.status()).isEqualTo(401);
        assertThat(response.<String>json("$.code")).isEqualTo("BAD_CREDENTIALS");
    }

    @Test
    void US02_invalidBodyIs400() {
        api.get("/api/me");

        var response = api.post("/api/auth/login", "{\"email\":\"sara@acme.test\"}");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.<String>json("$.code")).isEqualTo("VALIDATION_FAILED");
        assertThat(response.<String>json("$.errors[0].column")).isEqualTo("password");
    }

    /** The SPA's CSRF bootstrap (api-conventions): GET /api/me on start gives it the token. */
    @Test
    void US02_meWithoutSessionIs401AndSetsCsrfCookie() {
        var response = api.get("/api/me");

        assertThat(response.status()).isEqualTo(401);
        assertThat(response.<String>json("$.code")).isEqualTo("NOT_AUTHENTICATED");
        assertThat(api.cookie("XSRF-TOKEN")).isNotBlank();
    }

    @Test
    void US02_meReturnsSignedInUser() {
        User sara = createUser("sara@acme.test", true);
        api.signIn("sara@acme.test", PASSWORD);

        var response = api.get("/api/me");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.<Integer>json("$.id")).isEqualTo(sara.id().intValue());
        assertThat(response.<String>json("$.displayName")).isEqualTo("Sara");
    }

    /** Session fixation: an existing session id must not survive a sign-in. */
    @Test
    void US02_newSessionIdOnSignIn() {
        createUser("sara@acme.test", true);
        api.signIn("sara@acme.test", PASSWORD);
        String before = api.cookie("SESSION");

        api.signIn("sara@acme.test", PASSWORD);

        assertThat(api.cookie("SESSION")).isNotBlank().isNotEqualTo(before);
    }

    @Test
    void US02_csrfTokenRotatedOnSignIn() {
        createUser("sara@acme.test", true);
        api.get("/api/me");
        String before = api.cookie("XSRF-TOKEN");

        api.post(
                "/api/auth/login",
                "{\"email\":\"sara@acme.test\",\"password\":\"" + PASSWORD + "\"}");
        api.get("/api/me");

        assertThat(api.cookie("XSRF-TOKEN")).isNotBlank().isNotEqualTo(before);
    }

    @Test
    void CSRF_loginWithoutTokenIs403() {
        createUser("sara@acme.test", true);

        var response =
                api.postWithoutCsrf(
                        "/api/auth/login",
                        "{\"email\":\"sara@acme.test\",\"password\":\"" + PASSWORD + "\"}");

        assertThat(response.status()).isEqualTo(403);
        assertThat(response.<String>json("$.code")).isEqualTo("CSRF_INVALID");
    }

    /**
     * ADR-003 "survives a restart": the session lives only in PostgreSQL, indexed by user id (P-5),
     * so no state is lost when the app sleeps or restarts.
     */
    @Test
    void US02_sessionIsStoredInPostgres() {
        User sara = createUser("sara@acme.test", true);
        api.signIn("sara@acme.test", PASSWORD);

        List<String> principals =
                jdbc.sql("select principal_name from spring_session").query(String.class).list();

        assertThat(principals).containsExactly(String.valueOf(sara.id()));
    }
}
