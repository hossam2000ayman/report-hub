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

    private java.net.http.HttpResponse<byte[]> raw(String path) throws Exception {
        try (var http = java.net.http.HttpClient.newHttpClient()) {
            return http.send(
                    java.net.http.HttpRequest.newBuilder(
                                    java.net.URI.create("http://localhost:" + port + path))
                            .header("Accept-Encoding", "gzip")
                            .build(),
                    java.net.http.HttpResponse.BodyHandlers.ofByteArray());
        }
    }

    /** H4 performance: Vite's content-hashed files are compressed and cached for a year. */
    @Test
    void H4_hashedAssetsAreCompressedAndCachedForAYear() throws Exception {
        var asset = raw("/assets/app-test1234.js");

        assertThat(asset.statusCode()).isEqualTo(200);
        assertThat(asset.headers().firstValue("Content-Encoding")).hasValue("gzip");
        assertThat(asset.headers().firstValue("Cache-Control").orElse(""))
                .contains("max-age=31536000")
                .contains("immutable");
    }

    /** index.html is never cached, so a new deploy shows up on the next load. */
    @Test
    void H4_indexIsNeverCached() throws Exception {
        for (String path : java.util.List.of("/", "/dashboard/deep/link")) {
            var index = raw(path);
            assertThat(index.headers().firstValue("Cache-Control").orElse(""))
                    .as(path)
                    .contains("no-store");
        }
    }
}
