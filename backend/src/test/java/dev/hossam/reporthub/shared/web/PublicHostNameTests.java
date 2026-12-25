package dev.hossam.reporthub.shared.web;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.TestcontainersConfiguration;
import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * D3 (ADR-011): visitors reach the app under its public host name, not localhost. The
 * localhost-only check belongs to the local management server and must never run on the
 * application's own port. Raw socket, because Java's HTTP clients don't let a test set the Host
 * header.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class PublicHostNameTests {

    @Value("${local.server.port}")
    int port;

    @Test
    void D3_theAppAnswersUnderItsPublicHostName() throws IOException {
        assertThat(statusOf("/actuator/health/liveness", "reporthub.example")).isEqualTo(200);
    }

    @Test
    void D3_onlyHealthIsExposedUnderThePublicHostName() throws IOException {
        assertThat(statusOf("/actuator/env", "reporthub.example")).isEqualTo(404);
    }

    private int statusOf(String path, String host) throws IOException {
        String request =
                "GET " + path + " HTTP/1.1\r\nHost: " + host + "\r\nConnection: close\r\n\r\n";
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.getOutputStream().write(request.getBytes(StandardCharsets.UTF_8));
            socket.getOutputStream().flush();
            String statusLine =
                    new String(socket.getInputStream().readNBytes(12), StandardCharsets.US_ASCII);
            return Integer.parseInt(statusLine.substring(9, 12)); // "HTTP/1.1 200"
        }
    }
}
