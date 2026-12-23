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
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * BR-05 base (spec §5 role matrix, decision P-8): every endpoint says who may call it, and the
 * rules hold on the real server for each role.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class RoleRulesTests {

    private static final String PASSWORD = "correct-horse-1";

    /** Endpoints that anyone may call; everything else under /api must carry @PreAuthorize. */
    private static final Set<String> PUBLIC_ENDPOINTS = Set.of("POST /api/auth/login");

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

    /**
     * Admin-only endpoints are refused at the URL level too, before the body is read
     * (AdminEndpoints). This keeps that list and the @PreAuthorize(ADMIN_ONLY) annotations equal.
     */
    @Test
    void BR05_urlAdminRulesMatchTheAnnotations() {
        Set<String> annotatedAdminOnly =
                mappings.getHandlerMethods().entrySet().stream()
                        .filter(e -> Roles.ADMIN_ONLY.equals(ruleOf(e.getValue())))
                        .flatMap(e -> endpoints(e.getKey()).stream())
                        .collect(java.util.stream.Collectors.toSet());

        assertThat(annotatedAdminOnly).isEqualTo(AdminEndpoints.ALL);
    }

    private static String ruleOf(HandlerMethod handler) {
        PreAuthorize rule =
                AnnotatedElementUtils.findMergedAnnotation(handler.getMethod(), PreAuthorize.class);
        if (rule == null) {
            rule =
                    AnnotatedElementUtils.findMergedAnnotation(
                            handler.getBeanType(), PreAuthorize.class);
        }
        return rule == null ? null : rule.value();
    }

    @ParameterizedTest(name = "{0} {1} {2} → {3}")
    @CsvSource({
        // who,      method, path,                 status
        "anonymous, GET,    /api/me,              401",
        "VIEWER,    GET,    /api/me,              200",
        "UPLOADER,  GET,    /api/me,              200",
        "ADMIN,     GET,    /api/me,              200",
        // 400 = allowed in (the empty body is then refused by validation)
        "anonymous, GET,    /api/users,           401",
        "VIEWER,    GET,    /api/users,           403",
        "UPLOADER,  GET,    /api/users,           403",
        "ADMIN,     GET,    /api/users,           200",
        "anonymous, GET,    /api/sites,           401",
        "VIEWER,    GET,    /api/sites,           200",
        "UPLOADER,  GET,    /api/sites,           200",
        "ADMIN,     GET,    /api/sites,           200",
        "anonymous, GET,    /api/company,         401",
        "VIEWER,    GET,    /api/company,         200",
        "UPLOADER,  PUT,    /api/company,         403",
        "ADMIN,     PUT,    /api/company,         400",
        "VIEWER,    POST,   /api/users,           403",
        "UPLOADER,  PUT,    /api/users/1,         403",
        "VIEWER,    POST,   /api/users/1/reset-password, 403",
        // 400 = allowed in (the empty body is then refused by validation)
        "anonymous, POST,   /api/sites,           401",
        "VIEWER,    POST,   /api/sites,           403",
        "UPLOADER,  POST,   /api/sites,           403",
        "ADMIN,     POST,   /api/sites,           400",
        "VIEWER,    PUT,    /api/sites/1,         403",
        "UPLOADER,  PUT,    /api/sites/1,         403",
        // dashboard (F5): every role is let in; 400 = in, then the missing filters are refused
        "anonymous, GET,    /api/dashboard,       401",
        "VIEWER,    GET,    /api/dashboard,       400",
        "UPLOADER,  GET,    /api/dashboard,       400",
        "ADMIN,     GET,    /api/dashboard,       400",
        "anonymous, PUT,    /api/me/password,     401",
        "VIEWER,    PUT,    /api/me/password,     400",
        "UPLOADER,  PUT,    /api/me/password,     400",
        "ADMIN,     PUT,    /api/me/password,     400",
        // D1 diagnostics: admin only
        "anonymous, GET,    /api/diagnostics/client-address, 401",
        "VIEWER,    GET,    /api/diagnostics/client-address, 403",
        "UPLOADER,  GET,    /api/diagnostics/client-address, 403",
        "ADMIN,     GET,    /api/diagnostics/client-address, 200",
    })
    void BR05_roleMatrix(String who, String method, String path, int status) {
        ApiClient api = clientFor(who);

        var response =
                switch (method) {
                    case "PUT" -> api.put(path, "{}");
                    case "POST" -> api.post(path, "{}");
                    default -> api.get(path);
                };

        assertThat(response.status()).isEqualTo(status);
        if (status == 403) {
            assertThat(response.<String>json("$.code")).isEqualTo("ACCESS_DENIED");
        }
    }

    /** H3: the demo banner endpoint doesn't exist outside the local and demo profiles. */
    @Test
    void NFR06_noDemoEndpointOutsideTheDemo() {
        var response = clientFor("anonymous").get("/api/demo");

        assertThat(response.status()).isEqualTo(404);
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
