package dev.hossam.reporthub.shared.security;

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
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * BR-05 base (spec §5 role matrix, decision P-8): every endpoint says who may call it, and the
 * rules hold on the real server for each role.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import({TestcontainersConfiguration.class, RoleRulesTests.AdminOnlyEndpoint.class})
class RoleRulesTests {

    private static final String PASSWORD = "correct-horse-1";

    /** Endpoints that anyone may call; everything else under /api must carry @PreAuthorize. */
    private static final Set<String> PUBLIC_ENDPOINTS = Set.of("POST /api/auth/login");

    /** Until F1.3 brings real admin endpoints: proves that a method rule refuses other roles. */
    @TestConfiguration(proxyBeanMethods = false)
    @RestController
    static class AdminOnlyEndpoint {
        @GetMapping("/api/test/admin-only")
        @PreAuthorize(Roles.ADMIN_ONLY)
        String adminOnly() {
            return "ok";
        }
    }

    @Value("${local.server.port}")
    int port;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping mappings;

    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JdbcClient jdbc;

    @BeforeEach
    void oneUserPerRole() {
        TestDatabase.deleteUsers(jdbc);
        for (Role role : Role.values()) {
            User user =
                    User.newUser(
                            EmailAddress.of(role.name().toLowerCase() + "@acme.test"),
                            passwordEncoder.encode(PASSWORD),
                            role.name(),
                            role,
                            Set.of(),
                            Instant.now());
            // Signed-in users who already changed their temporary password
            users.save(
                    new User(
                            null,
                            user.email(),
                            user.passwordHash(),
                            user.displayName(),
                            role,
                            true,
                            false,
                            user.siteIds(),
                            user.createdAt()));
        }
    }

    /** Deny by default: an endpoint without a rule fails the build, not a security review. */
    @Test
    void BR05_everyApiEndpointDeclaresWhoMayCallIt() {
        List<String> unprotected =
                mappings.getHandlerMethods().entrySet().stream()
                        .flatMap(e ->
                                endpoints(e.getKey()).stream()
                                        .filter(endpoint -> endpoint.contains(" /api/"))
                                        .filter(endpoint -> !PUBLIC_ENDPOINTS.contains(endpoint))
                                        .filter(endpoint -> !hasRule(e.getValue())))
                        .toList();

        assertThat(unprotected).as("/api endpoints without @PreAuthorize").isEmpty();
    }

    @ParameterizedTest(name = "{0} {1} {2} → {3}")
    @CsvSource({
        // who,      method, path,                 status
        "anonymous, GET,    /api/me,              401",
        "VIEWER,    GET,    /api/me,              200",
        "UPLOADER,  GET,    /api/me,              200",
        "ADMIN,     GET,    /api/me,              200",
        "anonymous, GET,    /api/test/admin-only, 401",
        "VIEWER,    GET,    /api/test/admin-only, 403",
        "UPLOADER,  GET,    /api/test/admin-only, 403",
        "ADMIN,     GET,    /api/test/admin-only, 200",
        // 400 = allowed in (the empty body is then refused by validation)
        "anonymous, GET,    /api/sites,           401",
        "VIEWER,    GET,    /api/sites,           200",
        "UPLOADER,  GET,    /api/sites,           200",
        "ADMIN,     GET,    /api/sites,           200",
        "anonymous, PUT,    /api/me/password,     401",
        "VIEWER,    PUT,    /api/me/password,     400",
        "UPLOADER,  PUT,    /api/me/password,     400",
        "ADMIN,     PUT,    /api/me/password,     400",
    })
    void BR05_roleMatrix(String who, String method, String path, int status) {
        ApiClient api = clientFor(who);

        var response = method.equals("PUT") ? api.put(path, "{}") : api.get(path);

        assertThat(response.status()).isEqualTo(status);
        if (status == 403) {
            assertThat(response.<String>json("$.code")).isEqualTo("ACCESS_DENIED");
        }
    }

    /** A path with no endpoint never answers with data, whoever asks. */
    @Test
    void BR05_unknownApiPathForSignedInUserIs404() {
        var response = clientFor("ADMIN").get("/api/no-such-thing");

        assertThat(response.status()).isEqualTo(404);
        assertThat(response.<String>json("$.code")).isEqualTo("NOT_FOUND");
    }

    private ApiClient clientFor(String who) {
        ApiClient api = new ApiClient(port);
        if (who.equals("anonymous")) {
            api.get("/api/me"); // CSRF token, like the SPA on start; then the 401 is about sign-in
        } else {
            assertThat(api.signIn(who.toLowerCase() + "@acme.test", PASSWORD).status())
                    .isEqualTo(200);
        }
        return api;
    }

    private static List<String> endpoints(RequestMappingInfo info) {
        Set<String> methods =
                info.getMethodsCondition().getMethods().stream()
                        .map(Enum::name)
                        .collect(java.util.stream.Collectors.toSet());
        Set<String> verbs = methods.isEmpty() ? Set.of("ANY") : methods;
        return info.getPatternValues().stream()
                .flatMap(path -> verbs.stream().map(verb -> verb + " " + path))
                .toList();
    }

    private static boolean hasRule(HandlerMethod handler) {
        return AnnotatedElementUtils.hasAnnotation(handler.getMethod(), PreAuthorize.class)
                || AnnotatedElementUtils.hasAnnotation(handler.getBeanType(), PreAuthorize.class);
    }
}
