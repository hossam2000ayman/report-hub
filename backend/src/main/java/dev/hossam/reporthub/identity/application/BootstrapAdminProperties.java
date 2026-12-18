package dev.hossam.reporthub.identity.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The first admin (decision D-2), from {@code ADMIN_EMAIL} and {@code ADMIN_INITIAL_PASSWORD} via
 * {@code reporthub.bootstrap.*} in application.yml. Both empty = no bootstrap.
 */
@ConfigurationProperties("reporthub.bootstrap")
public record BootstrapAdminProperties(String adminEmail, String adminInitialPassword) {

    boolean isComplete() {
        return adminEmail != null
                && !adminEmail.isBlank()
                && adminInitialPassword != null
                && !adminInitialPassword.isEmpty();
    }

    /** A record's default toString would print the password (e.g. in a startup error report). */
    @Override
    public String toString() {
        return "BootstrapAdminProperties[adminEmail=" + adminEmail + ", adminInitialPassword=***]";
    }
}
