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

    @Test
    void T0_apiIsDeniedUntilLoginExists() {
        var response = client().get().uri("/api/anything").retrieve().toBodilessEntity();

        assertThat(response.getStatusCode().value()).isEqualTo(403);
    }

    @Test
    void T0_noDefaultUserWithLoggedPassword() {
        assertThatThrownBy(() -> userDetailsService.loadUserByUsername("user"))
                .isInstanceOf(UsernameNotFoundException.class);
    }
}
