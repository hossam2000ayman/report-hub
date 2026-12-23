package dev.hossam.reporthub;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.health.actuate.endpoint.HealthEndpointGroups;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatusCode;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;

/**
 * D1 (ADR-007): Render's health check and UptimeRobot ping the liveness probe, which must not touch
 * the database, so Neon (free: 100 CU-hours a month) can scale to zero between real requests.
 * Readiness still includes the database, for diagnosis.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class HealthProbeTests {

    @Value("${local.server.port}")
    int port;

    @Autowired HealthEndpointGroups groups;
    @Autowired Environment environment;

    private RestClient client() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {})
                .build();
    }

    @Test
    void D1_livenessIsPublicAndNeverQueriesTheDatabase() {
        var liveness = groups.get("liveness");

        assertThat(liveness).isNotNull();
        assertThat(liveness.isMember("db")).isFalse();
        var response =
                client().get().uri("/actuator/health/liveness").retrieve().toEntity(String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"status\":\"UP\"");
    }

    @Test
    void D1_readinessIncludesTheDatabase() {
        var readiness = groups.get("readiness");

        assertThat(readiness).isNotNull();
        assertThat(readiness.isMember("db")).isTrue();
        var response =
                client().get().uri("/actuator/health/readiness").retrieve().toEntity(String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
    }

    /** The default (every minute) would keep Neon awake all month by itself. */
    @Test
    void D1_expiredSessionsAreCleanedHourlyNotEveryMinute() {
        assertThat(environment.getProperty("spring.session.jdbc.cleanup-cron"))
                .isEqualTo("0 0 * * * *");
    }
}
