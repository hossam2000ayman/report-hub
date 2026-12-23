package dev.hossam.reporthub.shared.db;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

/**
 * D1 security review: a remote database is reached only with {@code sslmode=verify-full}, so the
 * server's certificate and host name are checked (with {@code require} the PostgreSQL JDBC driver
 * encrypts but trusts any certificate, and Neon's own connection string says {@code require}).
 *
 * <p>Runs as a {@link BeanFactoryPostProcessor}: before Flyway or Hikari open the first connection.
 * Local hosts (the Compose network's {@code postgres}, {@code localhost}) need no certificate.
 */
@Configuration(proxyBeanMethods = false)
@Profile({"prod", "demo"})
public class DatabaseTlsGuard {

    private static final String PREFIX = "jdbc:postgresql://";
    private static final Set<String> LOOPBACK = Set.of("localhost", "127.0.0.1", "[::1]");

    @Bean
    static BeanFactoryPostProcessor databaseTlsCheck(Environment environment) {
        return beanFactory ->
                problem(environment.getProperty("spring.datasource.url"))
                        .ifPresent(message -> {
                            throw new IllegalStateException(message);
                        });
    }

    /**
     * @return why the URL is refused; empty if it is fine (or missing: Spring reports that itself).
     *     The message never repeats the URL, which can hold a user or password.
     */
    static Optional<String> problem(String url) {
        if (url == null || url.isBlank() || !url.startsWith(PREFIX)) {
            return Optional.empty();
        }
        String rest = url.substring(PREFIX.length());
        int end = indexOfAny(rest, '/', '?');
        String hosts = end < 0 ? rest : rest.substring(0, end);
        boolean allLocal = true;
        for (String hostAndPort : hosts.split(",")) {
            allLocal &= isLocal(host(hostAndPort));
        }
        if (allLocal) {
            return Optional.empty();
        }
        int query = rest.indexOf('?');
        String sslmode = null;
        if (query >= 0) {
            for (String parameter : rest.substring(query + 1).split("&")) {
                int eq = parameter.indexOf('=');
                if (eq > 0 && parameter.substring(0, eq).equalsIgnoreCase("sslmode")) {
                    sslmode = parameter.substring(eq + 1); // the driver takes the last one
                }
            }
        }
        if (sslmode != null && sslmode.equalsIgnoreCase("verify-full")) {
            return Optional.empty();
        }
        return Optional.of(
                "The database is remote but spring.datasource.url doesn't check its certificate: add"
                        + " sslmode=verify-full (and sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory"
                        + " to trust the JVM's CA list). See docs/runbook.md.");
    }

    private static String host(String hostAndPort) {
        if (hostAndPort.startsWith("[")) {
            int close = hostAndPort.indexOf(']');
            return close < 0 ? hostAndPort : hostAndPort.substring(0, close + 1);
        }
        int colon = hostAndPort.indexOf(':');
        return colon < 0 ? hostAndPort : hostAndPort.substring(0, colon);
    }

    /** Loopback, or a single-label name such as the Compose service {@code postgres}. */
    private static boolean isLocal(String host) {
        String lower = host.toLowerCase(Locale.ROOT);
        return LOOPBACK.contains(lower)
                || (!lower.isEmpty() && !lower.contains(".") && !lower.contains(":"));
    }

    private static int indexOfAny(String text, char a, char b) {
        int i = text.indexOf(a);
        int j = text.indexOf(b);
        return i < 0 ? j : (j < 0 ? i : Math.min(i, j));
    }
}
