package dev.hossam.reporthub.shared.web;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.ApiClient;
import dev.hossam.reporthub.TestcontainersConfiguration;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * Security review (H1, threat model DoS): a JSON body is read whole into memory, so every
 * non-multipart body is capped at 1 MB, also on the public sign-in endpoint and also when the
 * client sends no Content-Length (chunked).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class RequestBodyLimitTests {

    @Value("${local.server.port}")
    int port;

    private static String hugeLogin() {
        return "{\"email\":\"a@acme.test\",\"password\":\"" + "x".repeat(2 * 1024 * 1024) + "\"}";
    }

    @Test
    void H1_bigJsonBodyWithContentLengthIs413() {
        ApiClient client = new ApiClient(port);
        client.get("/api/me"); // CSRF token

        ApiClient.Response r = client.post("/api/auth/login", hugeLogin());

        assertThat(r.status()).isEqualTo(413);
        assertThat((String) r.json("$.code")).isEqualTo("REQUEST_TOO_LARGE");
    }

    @Test
    void H1_bigChunkedJsonBodyIs413() throws Exception {
        byte[] body = hugeLogin().getBytes(StandardCharsets.UTF_8);
        java.net.CookieManager cookies = new java.net.CookieManager();
        try (HttpClient http = HttpClient.newBuilder().cookieHandler(cookies).build()) {
            String base = "http://localhost:" + port;
            http.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/me")).build(),
                    HttpResponse.BodyHandlers.discarding()); // CSRF cookie, like the SPA
            String token =
                    cookies.getCookieStore().getCookies().stream()
                            .filter(c -> c.getName().equals("XSRF-TOKEN"))
                            .findFirst()
                            .orElseThrow()
                            .getValue();
            HttpRequest request =
                    HttpRequest.newBuilder(URI.create(base + "/api/auth/login"))
                            .header("Content-Type", "application/json")
                            .header("X-XSRF-TOKEN", token)
                            // unknown length: the client sends Transfer-Encoding: chunked
                            .POST(
                                    HttpRequest.BodyPublishers.ofInputStream(
                                            () -> new ByteArrayInputStream(body)))
                            .build();

            HttpResponse<String> r = http.send(request, HttpResponse.BodyHandlers.ofString());

            assertThat(r.statusCode()).isEqualTo(413);
            assertThat(r.body()).contains("REQUEST_TOO_LARGE");
        }
    }

    @Test
    void H1_normalBodiesStillWork() {
        ApiClient client = new ApiClient(port);

        ApiClient.Response r = client.signIn("nobody@acme.test", "wrong-password-1");

        assertThat(r.status()).isEqualTo(401); // read and judged as usual
    }
}
