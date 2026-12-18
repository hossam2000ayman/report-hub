package dev.hossam.reporthub;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatusCode;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;

/**
 * T0.3: the Boot app serves the Vue SPA and deep links fall back to index.html (ADR-002). Uses
 * {@code src/test/resources/static/index.html} as a stand-in for the built frontend.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class SpaFallbackTests {

    @Value("${local.server.port}")
    int port;

    private RestClient client() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {})
                .build();
    }

    @Test
    void T0_rootServesTheSpa() {
        var response = client().get().uri("/").retrieve().toEntity(String.class);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).contains("spa-index");
    }

    @Test
    void T0_deepLinkFallsBackToIndexHtml() {
        var response = client().get().uri("/some/deep/link").retrieve().toEntity(String.class);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).contains("spa-index");
    }

    @Test
    void T0_missingFileIsA404NotTheSpa() {
        var response = client().get().uri("/assets/missing.js").retrieve().toEntity(String.class);

        assertThat(response.getStatusCode().value()).isEqualTo(404);
    }

    @Test
    void T0_apiPathsNeverFallBackToTheSpa() {
        var response = client().get().uri("/api/anything").retrieve().toEntity(String.class);

        // 401 since F1.1a (decision P-3: anonymous → NOT_AUTHENTICATED); was 403 in T0.
        assertThat(response.getStatusCode().value()).isEqualTo(401);
        assertThat(response.getBody()).doesNotContain("spa-index");
    }
}
