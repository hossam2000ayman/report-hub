package dev.hossam.reporthub.shared.web;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.TestcontainersConfiguration;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * The local profile's management server, set up the same way (own port on 127.0.0.1, read-only
 * loggers): proves the Host check is really wired onto it. Raw sockets, because Java's HTTP clients
 * don't let a test set the Host header.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "management.server.port=0",
            "management.server.address=127.0.0.1",
            "management.endpoints.web.exposure.include=health,loggers,mappings",
            "management.endpoint.loggers.access=read-only"
        })
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class LocalManagementServerTests {

    @Value("${local.management.port}")
    int managementPort;

    @Test
    void localHostNameIsServed() throws IOException {
        assertThat(statusOf("GET", "/actuator/mappings", "localhost")).isEqualTo(200);
    }

    @Test
    void otherHostNameIsRefused_dnsRebinding() throws IOException {
        assertThat(statusOf("GET", "/actuator/mappings", "evil.example")).isEqualTo(403);
    }

    @Test
    void loggersCanBeReadButNotChanged() throws IOException {
        assertThat(statusOf("GET", "/actuator/loggers/ROOT", "localhost")).isEqualTo(200);
        assertThat(statusOf("POST", "/actuator/loggers/ROOT", "localhost"))
                .isGreaterThanOrEqualTo(400); // refused: read-only
    }

    private int statusOf(String method, String path, String host) throws IOException {
        String body = method.equals("POST") ? "{\"configuredLevel\":\"TRACE\"}" : "";
        String request =
                method
                        + " "
                        + path
                        + " HTTP/1.1\r\n"
                        + "Host: "
                        + host
                        + "\r\n"
                        + "Content-Type: application/json\r\n"
                        + "Content-Length: "
                        + body.length()
                        + "\r\n"
                        + "Connection: close\r\n\r\n"
                        + body;
        try (Socket socket = new Socket("127.0.0.1", managementPort)) {
            OutputStream out = socket.getOutputStream();
            out.write(request.getBytes(StandardCharsets.UTF_8));
            out.flush();
            InputStream in = socket.getInputStream();
            String statusLine = new String(in.readNBytes(12), StandardCharsets.US_ASCII);
            return Integer.parseInt(statusLine.substring(9, 12)); // "HTTP/1.1 200"
        }
    }
}
