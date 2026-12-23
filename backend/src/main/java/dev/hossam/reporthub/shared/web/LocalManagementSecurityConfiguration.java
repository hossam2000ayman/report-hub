package dev.hossam.reporthub.shared.web;

import org.springframework.boot.actuate.autoconfigure.web.ManagementContextConfiguration;
import org.springframework.boot.actuate.autoconfigure.web.ManagementContextType;
import org.springframework.context.annotation.Bean;

/**
 * Configuration for the separate management server only (CHILD context). It exists only when
 * Actuator runs on its own port, which is the local profile (127.0.0.1:8081); in prod Actuator
 * shares :8080 and this class isn't used. Registered in
 * META-INF/spring/...ManagementContextConfiguration.imports (Spring Boot docs).
 */
@ManagementContextConfiguration(value = ManagementContextType.CHILD, proxyBeanMethods = false)
public class LocalManagementSecurityConfiguration {

    /** A Filter bean in this context is registered on the management server for every path. */
    @Bean
    LocalhostOnlyFilter localhostOnlyFilter() {
        return new LocalhostOnlyFilter();
    }
}
