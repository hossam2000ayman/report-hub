package dev.hossam.reporthub.identity;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.ApiClient;
import dev.hossam.reporthub.TestDatabase;
import dev.hossam.reporthub.TestcontainersConfiguration;
import dev.hossam.reporthub.identity.domain.EmailAddress;
import dev.hossam.reporthub.identity.domain.Role;
import dev.hossam.reporthub.identity.domain.User;
import dev.hossam.reporthub.identity.domain.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

/** Spec F1 §2 "User administration" (US-01, US-16) with BR-09, BR-14, D-6, D-7. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class UserAdminTests {

    private static final String PASSWORD = "correct-horse-1";
    private static final String TEMPORARY = "temporary-pass-1";

    @Value("${local.server.port}")
    int port;

    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JdbcClient jdbc;

    private long adminId;
    private long w1;
    private long w2;
    private long w9;
    private ApiClient admin;

    @BeforeEach
    void adminAndSites() {
        TestDatabase.deleteUsersAndSites(jdbc);
        w1 = site("WH-01", true);
        w2 = site("WH-02", true);
        w9 = site("WH-09", false); // deactivated
        adminId = existingUser("admin@acme.test", Role.ADMIN, Set.of()).id();
        admin = signedIn("admin@acme.test", PASSWORD);
    }

    private long site(String code, boolean active) {
        return jdbc.sql(
                        "insert into site (code, name_en, name_ar, active) values (?, ?, ?, ?)"
                                + " returning id")
                .params(code, code, code, active)
                .query(Long.class)
                .single();
    }

    /** A user who already chose their own password. */
    private User existingUser(String email, Role role, Set<Long> sites) {
        return users.save(
                new User(
                        null,
                        EmailAddress.of(email),
                        passwordEncoder.encode(PASSWORD),
                        email,
                        role,
                        true,
                        false,
                        sites,
                        Instant.now()));
    }

    private ApiClient signedIn(String email, String password) {
        ApiClient api = new ApiClient(port);
        assertThat(api.signIn(email, password).status()).isEqualTo(200);
        return api;
    }

    private static String createBody(String email, String role, String password, List<Long> sites) {
        return """
        {"email":"%s","displayName":" Omar Ali ","role":"%s","temporaryPassword":"%s","siteIds":%s}
        """
                .formatted(email, role, password, sites);
    }

    private static String updateBody(String name, String role, boolean active, List<Long> sites) {
        return """
        {"displayName":"%s","role":"%s","active":%s,"siteIds":%s}
        """
                .formatted(name, role, active, sites);
    }

    private long createOmar(List<Long> sites) {
        var created =
                admin.post(
                        "/api/users", createBody("omar@acme.test", "UPLOADER", TEMPORARY, sites));
        assertThat(created.status()).isEqualTo(201);
        return created.<Integer>json("$.id").longValue();
    }

    private List<Map<String, Object>> audit(String action) {
        return jdbc.sql(
                        "select actor_id, entity_id, details::text as details from audit_log"
                                + " where action = ? order by id")
                .param(action)
                .query()
                .listOfRows();
    }

    @Test
    void US01_adminCreatesUser_auditedWithoutPassword() {
        var response =
                admin.post(
                        "/api/users",
                        createBody(" Omar@ACME.test ", "UPLOADER", TEMPORARY, List.of(w2, w1)));

        assertThat(response.status()).isEqualTo(201);
        long id = response.<Integer>json("$.id").longValue();
        assertThat(response.headers().getFirst(HttpHeaders.LOCATION)).endsWith("/api/users/" + id);
        assertThat(response.<String>json("$.email")).isEqualTo("omar@acme.test");
        assertThat(response.<String>json("$.displayName")).isEqualTo("Omar Ali"); // trimmed
        assertThat(response.<List<Integer>>json("$.siteIds")).containsExactly((int) w1, (int) w2);
        assertThat(response.<Boolean>json("$.active")).isTrue();
        assertThat(response.body()).doesNotContain("password").doesNotContain(TEMPORARY);

        ApiClient omar = signedIn("omar@acme.test", TEMPORARY);
        assertThat(omar.get("/api/me").<Boolean>json("$.mustChangePassword")).isTrue();

        var entry = audit("USER_CREATED").getFirst();
        assertThat(entry).containsEntry("actor_id", adminId).containsEntry("entity_id", id);
        assertThat((String) entry.get("details")).contains("UPLOADER").doesNotContain(TEMPORARY);
    }

    @Test
    void US01_duplicateEmailAnyCaseIs409() {
        createOmar(List.of(w1));

        var again =
                admin.post(
                        "/api/users", createBody("OMAR@acme.test", "VIEWER", TEMPORARY, List.of()));

        assertThat(again.status()).isEqualTo(409);
        assertThat(again.<String>json("$.code")).isEqualTo("DUPLICATE");
        assertThat(audit("USER_CREATED")).hasSize(1);
    }

    @Test
    void US01_adminGetsNoSiteList() {
        var response =
                admin.post(
                        "/api/users",
                        createBody("boss@acme.test", "ADMIN", TEMPORARY, List.of(w1)));

        assertThat(response.status()).isEqualTo(201);
        assertThat(response.<List<Integer>>json("$.siteIds")).isEmpty(); // admins see all
    }

    @Test
    void US01_unknownOrInactiveSiteIs400() {
        var response =
                admin.post(
                        "/api/users",
                        createBody(
                                "omar@acme.test",
                                "UPLOADER",
                                TEMPORARY,
                                List.of(w1, w9, 999_999L)));

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.<String>json("$.code")).isEqualTo("VALIDATION_FAILED");
        assertThat(response.<String>json("$.errors[0].column")).isEqualTo("siteIds");
        assertThat(response.<String>json("$.errors[0].code")).isEqualTo("UNKNOWN_OR_INACTIVE_SITE");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
        "too short password, omar@acme.test, short-1,           temporaryPassword, TOO_SHORT",
        "invalid email,      not-an-email,   temporary-pass-1,  email,             INVALID_EMAIL",
    })
    void US01_invalidFieldsAre400(
            String name, String email, String password, String field, String code) {
        var response = admin.post("/api/users", createBody(email, "VIEWER", password, List.of()));

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.<String>json("$.errors[0].column")).isEqualTo(field);
        assertThat(response.<String>json("$.errors[0].code")).isEqualTo(code);
    }

    @Test
    void BR14_deactivateSignsOutAndBlocksSignIn() {
        long omarId = createOmar(List.of(w1));
        ApiClient omar = signedIn("omar@acme.test", TEMPORARY);

        var update =
                admin.put(
                        "/api/users/" + omarId,
                        updateBody("Omar Ali", "UPLOADER", false, List.of(w1)));

        assertThat(update.status()).isEqualTo(200);
        assertThat(update.<Boolean>json("$.active")).isFalse();
        assertThat(omar.get("/api/me").status()).isEqualTo(401); // signed out now
        var again = new ApiClient(port).signIn("omar@acme.test", TEMPORARY);
        assertThat(again.status()).isEqualTo(401);
        assertThat(again.<String>json("$.code")).isEqualTo("BAD_CREDENTIALS");
        assertThat((String) audit("USER_UPDATED").getFirst().get("details")).contains("active");
        assertThat(audit("USER_CREATED")).hasSize(1); // history kept
    }

    @Test
    void D7_siteChangeEndsSessionsAndNewSitesApply() {
        long omarId = createOmar(List.of(w1));
        ApiClient omar = signedIn("omar@acme.test", TEMPORARY);

        admin.put("/api/users/" + omarId, updateBody("Omar Ali", "UPLOADER", true, List.of(w2)));

        assertThat(omar.get("/api/me").status()).isEqualTo(401);
        var me = signedIn("omar@acme.test", TEMPORARY).get("/api/me");
        assertThat(me.<List<Integer>>json("$.siteIds")).containsExactly((int) w2);
    }

    @Test
    void D7_nameOnlyChangeKeepsSessions() {
        long omarId = createOmar(List.of(w1));
        ApiClient omar = signedIn("omar@acme.test", TEMPORARY);

        admin.put("/api/users/" + omarId, updateBody("Omar A.", "UPLOADER", true, List.of(w1)));

        assertThat(omar.get("/api/me").status()).isEqualTo(200);
    }

    @Test
    void BR09_updateWithoutChangesWritesNoAudit() {
        long omarId = createOmar(List.of(w1));

        var update =
                admin.put(
                        "/api/users/" + omarId,
                        updateBody("Omar Ali", "UPLOADER", true, List.of(w1)));

        assertThat(update.status()).isEqualTo(200);
        assertThat(audit("USER_UPDATED")).isEmpty();
    }

    @Test
    void US16_alreadyAssignedSiteMayStayAfterItWasDeactivated() {
        long omarId = createOmar(List.of(w1));
        jdbc.sql("update site set active = false where id = ?").param(w1).update();

        var update =
                admin.put(
                        "/api/users/" + omarId,
                        updateBody("Omar A.", "UPLOADER", true, List.of(w1)));
        var addInactive =
                admin.put(
                        "/api/users/" + omarId,
                        updateBody("Omar A.", "UPLOADER", true, List.of(w1, w9)));

        assertThat(update.status()).isEqualTo(200);
        assertThat(addInactive.status()).isEqualTo(400); // newly added inactive site: refused
    }

    @Test
    void US16_resetPasswordEndsSessionsAndRequiresChange() {
        long omarId = existingUser("omar@acme.test", Role.UPLOADER, Set.of(w1)).id();
        ApiClient omar = signedIn("omar@acme.test", PASSWORD);

        var reset =
                admin.post(
                        "/api/users/" + omarId + "/reset-password",
                        "{\"temporaryPassword\":\"" + TEMPORARY + "\"}");

        assertThat(reset.status()).isEqualTo(204);
        assertThat(omar.get("/api/me").status()).isEqualTo(401);
        assertThat(new ApiClient(port).signIn("omar@acme.test", PASSWORD).status()).isEqualTo(401);
        var me = signedIn("omar@acme.test", TEMPORARY).get("/api/me");
        assertThat(me.<Boolean>json("$.mustChangePassword")).isTrue();
        assertThat(audit("USER_PASSWORD_RESET"))
                .singleElement()
                .satisfies(
                        row -> assertThat((String) row.get("details")).doesNotContain(TEMPORARY));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
        "own role,       PUT,  '{\"displayName\":\"a\",\"role\":\"VIEWER\",\"active\":true,\"siteIds\":[]}'",
        "deactivate self, PUT, '{\"displayName\":\"a\",\"role\":\"ADMIN\",\"active\":false,\"siteIds\":[]}'",
        "reset own,      POST, '{\"temporaryPassword\":\"temporary-pass-1\"}'",
    })
    void D6_adminCantLockThemselvesOut(String name, String method, String body) {
        var response =
                method.equals("PUT")
                        ? admin.put("/api/users/" + adminId, body)
                        : admin.post("/api/users/" + adminId + "/reset-password", body);

        assertThat(response.status()).isEqualTo(409);
        assertThat(response.<String>json("$.code")).isEqualTo("SELF_CHANGE_NOT_ALLOWED");
    }

    @Test
    void D6_adminMayRenameThemselves() {
        var response =
                admin.put("/api/users/" + adminId, updateBody("Boss", "ADMIN", true, List.of()));

        assertThat(response.status()).isEqualTo(200);
        assertThat(admin.get("/api/me").status()).isEqualTo(200); // still signed in
    }

    @Test
    void US16_unknownUserIs404() {
        assertThat(
                        admin.put("/api/users/999999", updateBody("x", "VIEWER", true, List.of()))
                                .status())
                .isEqualTo(404);
        assertThat(
                        admin.post(
                                        "/api/users/999999/reset-password",
                                        "{\"temporaryPassword\":\"" + TEMPORARY + "\"}")
                                .status())
                .isEqualTo(404);
    }

    @Test
    void US16_listIsPagedAndSorted() {
        existingUser("carol@acme.test", Role.VIEWER, Set.of(w1));
        existingUser("bob@acme.test", Role.UPLOADER, Set.of());

        var first = admin.get("/api/users?size=2&sort=email,asc");
        var second = admin.get("/api/users?page=1&size=2&sort=email,asc");

        assertThat(first.status()).isEqualTo(200);
        assertThat(first.<List<String>>json("$.items[*].email"))
                .containsExactly("admin@acme.test", "bob@acme.test");
        assertThat(first.<Integer>json("$.totalItems")).isEqualTo(3);
        assertThat(first.<Integer>json("$.page")).isZero();
        assertThat(first.<Integer>json("$.size")).isEqualTo(2);
        assertThat(second.<List<String>>json("$.items[*].email"))
                .containsExactly("carol@acme.test");
        assertThat(first.body()).doesNotContain("password");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
        "size over 100, /api/users?size=101,             size",
        "negative page, /api/users?page=-1,              page",
        "unknown sort,  '/api/users?sort=passwordHash,asc', sort",
    })
    void US16_badPagingIs400(String name, String path, String field) {
        var response = admin.get(path);

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.<String>json("$.code")).isEqualTo("VALIDATION_FAILED");
        assertThat(response.<String>json("$.errors[0].column")).isEqualTo(field);
    }
}
