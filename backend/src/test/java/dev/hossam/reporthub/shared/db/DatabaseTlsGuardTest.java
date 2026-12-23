package dev.hossam.reporthub.shared.db;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * D1 security review: with {@code sslmode=require} the PostgreSQL JDBC driver encrypts but never
 * checks the server's certificate, so a machine between Render and Neon could pose as the database.
 * A remote database must be reached with {@code sslmode=verify-full}; Neon's own connection string
 * says {@code require}, so pasting it unchanged must stop the start-up.
 */
class DatabaseTlsGuardTest {

    @ParameterizedTest
    @ValueSource(
            strings = {
                "jdbc:postgresql://ep-x-123.eu-central-1.aws.neon.tech/reporthub?sslmode=require",
                "jdbc:postgresql://ep-x-123.eu-central-1.aws.neon.tech/reporthub",
                "jdbc:postgresql://ep-x.neon.tech:5432/db?sslmode=verify-ca",
                "jdbc:postgresql://ep-x.neon.tech/db?sslmode=prefer&channelBinding=require",
                "jdbc:postgresql://db.example.com/db?sslmode=VERIFY-FULL-not",
                // the driver reads only lowercase "sslmode": this one falls back to "prefer"
                "jdbc:postgresql://ep-x.neon.tech/db?SSLMODE=verify-full",
                "jdbc:postgresql://ep-x.neon.tech/db?sslmode=verify-full"
                        + "&sslfactory=org.postgresql.ssl.NonValidatingFactory",
                "jdbc:postgresql://ep-x.neon.tech/db?sslmode=verify-full&sslfactory=com.evil.Trust",
                "jdbc:postgresql://ep-x.neon.tech/db?sslmode=verify-full"
                        + "&sslhostnameverifier=com.evil.AnyHost",
                "jdbc:postgresql://localhost,ep-x.neon.tech/db",
                "jdbc:postgresql://10.0.0.5/db",
            })
    void D1_remoteDatabaseWithoutCertificateCheckIsRefused(String url) {
        assertThat(DatabaseTlsGuard.problem(url)).isPresent();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "jdbc:postgresql://ep-x.neon.tech/reporthub?sslmode=verify-full",
                "jdbc:postgresql://ep-x.neon.tech:5432/reporthub?sslmode=verify-full"
                        + "&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory",
                "jdbc:postgresql://ep-x.neon.tech/db?sslmode=verify-full"
                        + "&sslfactory=org.postgresql.ssl.LibPQFactory",
            })
    void D1_remoteDatabaseWithFullVerificationIsAccepted(String url) {
        assertThat(DatabaseTlsGuard.problem(url)).isEmpty();
    }

    /**
     * The Docker network of infra/docker-compose.yml (E2E, local demo) and the developer's machine.
     */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "jdbc:postgresql://postgres:5432/reporthub",
                "jdbc:postgresql://localhost:5432/reporthub",
                "jdbc:postgresql://127.0.0.1/reporthub",
                "jdbc:postgresql://[::1]:5432/reporthub",
            })
    void D1_localDatabaseNeedsNoCertificate(String url) {
        assertThat(DatabaseTlsGuard.problem(url)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  "})
    void D1_missingUrlIsLeftToSpringsOwnError(String url) {
        assertThat(DatabaseTlsGuard.problem(url)).isEmpty();
        assertThat(DatabaseTlsGuard.problem(null)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"jdbc:postgresql://ep-x.neon.tech/db?sslmode=require"})
    void D1_theMessageNeverRepeatsTheUrl(String url) {
        // the URL can carry a user or password as parameters: never echo it into logs
        assertThat(DatabaseTlsGuard.problem(url).orElseThrow())
                .doesNotContain("neon.tech")
                .contains("sslmode=verify-full");
    }

    private static final String NEON_AS_PASTED =
            "spring.datasource.url=jdbc:postgresql://ep-x.neon.tech/db?sslmode=require";

    @Test
    void D1_demoAndProdRefuseToStartWithAnUnverifiedRemoteDatabase() {
        for (String profile : new String[] {"demo", "prod"}) {
            new ApplicationContextRunner()
                    .withUserConfiguration(DatabaseTlsGuard.class)
                    .withPropertyValues("spring.profiles.active=" + profile, NEON_AS_PASTED)
                    .run(context ->
                            assertThat(context)
                                    .hasFailed()
                                    .getFailure()
                                    .hasMessageContaining("sslmode=verify-full"));
        }
    }

    @Test
    void D1_otherProfilesAreNotChecked() {
        new ApplicationContextRunner()
                .withUserConfiguration(DatabaseTlsGuard.class)
                .withPropertyValues("spring.profiles.active=local", NEON_AS_PASTED)
                .run(context -> assertThat(context).hasNotFailed());
    }

    /**
     * Hikari hands its data-source-properties to the driver as defaults; the URL wins over them.
     */
    @Test
    void D1_dataSourcePropertiesAreCheckedTheWayTheDriverUsesThem() {
        String neon = "jdbc:postgresql://ep-x.neon.tech/db";

        assertThat(DatabaseTlsGuard.problem(neon, Map.of("sslmode", "verify-full"))).isEmpty();
        assertThat(
                        DatabaseTlsGuard.problem(
                                neon + "?sslmode=require", Map.of("sslmode", "verify-full")))
                .isPresent();
        assertThat(
                        DatabaseTlsGuard.problem(
                                neon + "?sslmode=verify-full",
                                Map.of("sslfactory", "org.postgresql.ssl.NonValidatingFactory")))
                .isPresent();
    }
}
