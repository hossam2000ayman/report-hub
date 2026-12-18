package dev.hossam.reporthub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;

/**
 * T0 acceptance: the app boots on a real PostgreSQL, Flyway runs, health is public, the API is
 * closed.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class WalkingSkeletonTests {

    @Value("${local.server.port}")
    int port;

    @Autowired Flyway flyway;

    @Autowired UserDetailsService userDetailsService;

    private RestClient client() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {})
                .build();
    }

    @Test
    void T0_flywayRanAgainstPostgres() {
        assertThat(flyway.info()).isNotNull();
        assertThat(flyway.getConfiguration().getDataSource()).isNotNull();
    }

    @Test
    void T0_healthEndpointIsPublicAndUp() {
        var response = client().get().uri("/actuator/health").retrieve().toEntity(String.class);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"status\":\"UP\"");
    }

    /** Decision P-3: anonymous → 401 NOT_AUTHENTICATED as problem+json (was a bare 403 in T0). */
    @Test
    void T0_apiIsDeniedUntilLoginExists() {
        var response = client().get().uri("/api/anything").retrieve().toEntity(String.class);

        assertThat(response.getStatusCode().value()).isEqualTo(401);
        assertThat(response.getHeaders().getContentType())
                .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).contains("\"code\":\"NOT_AUTHENTICATED\"");
    }

    /** A POST without the CSRF token is refused before anything else (threat model: CSRF). */
    @Test
    void CSRF_postWithoutTokenIs403CsrfInvalid() {
        var response = client().post().uri("/api/anything").retrieve().toEntity(String.class);

        assertThat(response.getStatusCode().value()).isEqualTo(403);
        assertThat(response.getBody()).contains("\"code\":\"CSRF_INVALID\"");
    }

    @Test
    void T0_noDefaultUserWithLoggedPassword() {
        assertThatThrownBy(() -> userDetailsService.loadUserByUsername("user"))
                .isInstanceOf(UsernameNotFoundException.class);
    }
}
