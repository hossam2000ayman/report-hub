package dev.hossam.reporthub.shared.db;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import org.postgresql.Driver;
import org.postgresql.PGProperty;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

/**
 * D1 security review: a remote database is reached only with the certificate and host name checked.
 * With {@code sslmode=require} (what Neon's connection string says) the PostgreSQL JDBC driver
 * encrypts but trusts any certificate, so a machine in between could pose as the database.
 *
 * <p>The settings are read with the <b>driver's own parser</b> ({@link Driver#parseURL}), with
 * Hikari's {@code data-source-properties} as defaults exactly as the driver gets them, so the guard
 * sees what the driver will use (no parser differential). Runs as a {@link
 * BeanFactoryPostProcessor}: before Flyway or Hikari open the first connection. Local hosts (the
 * Compose network's {@code postgres}, {@code localhost}) need no certificate.
 */
@Configuration(proxyBeanMethods = false)
@Profile({"prod", "demo"})
public class DatabaseTlsGuard {

    private static final String PREFIX = "jdbc:postgresql:";
    private static final Set<String> LOOPBACK = Set.of("localhost", "127.0.0.1", "[::1]", "::1");

    /** Factories that check the certificate: the JVM's CA list, or libpq-style root.crt. */
    private static final Set<String> VERIFYING_FACTORIES =
            Set.of("org.postgresql.ssl.DefaultJavaSSLFactory", "org.postgresql.ssl.LibPQFactory");

    private static final String FIX =
            " Use sslmode=verify-full with sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory (the JVM's"
                    + " CA list) and no sslhostnameverifier. See docs/runbook.md.";

    @Bean
    static BeanFactoryPostProcessor databaseTlsCheck(Environment environment) {
        return beanFactory -> {
            Map<String, String> dataSourceProperties =
                    Binder.get(environment)
                            .bind(
                                    "spring.datasource.hikari.data-source-properties",
                                    Bindable.mapOf(String.class, String.class))
                            .orElse(Map.of());
            problem(environment.getProperty("spring.datasource.url"), dataSourceProperties)
                    .ifPresent(message -> {
                        throw new IllegalStateException(message);
                    });
        };
    }

    static Optional<String> problem(String url) {
        return problem(url, Map.of());
    }

    /**
     * @return why the settings are refused; empty if they are fine (or the URL is missing or not
     *     PostgreSQL: Spring and the driver report that themselves). The message never repeats the
     *     URL, which can hold a user or password.
     */
    static Optional<String> problem(String url, Map<String, String> dataSourceProperties) {
        if (url == null || url.isBlank() || !url.startsWith(PREFIX)) {
            return Optional.empty();
        }
        Properties defaults = new Properties();
        defaults.putAll(dataSourceProperties);
        Properties settings = Driver.parseURL(url, defaults);
        if (settings == null) {
            return Optional.of("spring.datasource.url is not a valid PostgreSQL JDBC URL." + FIX);
        }
        String hosts = PGProperty.PG_HOST.get(settings);
        if (hosts != null && allLocal(hosts)) {
            return Optional.empty();
        }
        if (!"verify-full".equals(PGProperty.SSL_MODE.get(settings))) {
            return Optional.of(
                    "The database is remote but its certificate isn't checked (sslmode must be"
                            + " verify-full)."
                            + FIX);
        }
        String factory = PGProperty.SSL_FACTORY.get(settings);
        if (factory != null && !VERIFYING_FACTORIES.contains(factory)) {
            return Optional.of(
                    "The database is remote but sslfactory may skip the certificate check." + FIX);
        }
        if (PGProperty.SSL_HOSTNAME_VERIFIER.get(settings) != null) {
            return Optional.of(
                    "The database is remote but sslhostnameverifier replaces the host name check."
                            + FIX);
        }
        return Optional.empty();
    }

    private static boolean allLocal(String hosts) {
        for (String host : hosts.split(",")) {
            String lower = host.trim().toLowerCase(Locale.ROOT);
            boolean singleLabel = !lower.isEmpty() && !lower.contains(".") && !lower.contains(":");
            if (!LOOPBACK.contains(lower) && !singleLabel) {
                return false;
            }
        }
        return true;
    }
}
