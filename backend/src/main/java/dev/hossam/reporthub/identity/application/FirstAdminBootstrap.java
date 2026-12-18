package dev.hossam.reporthub.identity.application;

import dev.hossam.reporthub.identity.domain.EmailAddress;
import dev.hossam.reporthub.identity.domain.PasswordPolicy;
import dev.hossam.reporthub.identity.domain.Role;
import dev.hossam.reporthub.identity.domain.User;
import dev.hossam.reporthub.identity.domain.UserRepository;
import java.time.Clock;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Decision D-2: on an empty production database, create the first ADMIN from environment variables.
 * No default password exists in code; the admin must change it at first sign-in. Runs once after
 * startup ({@link ApplicationRunner}); does nothing once any user exists.
 */
@Component
@EnableConfigurationProperties(BootstrapAdminProperties.class)
public class FirstAdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(FirstAdminBootstrap.class);

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;
    private final BootstrapAdminProperties properties;

    public FirstAdminBootstrap(
            UserRepository users,
            PasswordEncoder passwordEncoder,
            Clock clock,
            BootstrapAdminProperties properties) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (users.count() > 0) {
            return;
        }
        if (!properties.isComplete()) {
            log.warn(
                    "No users yet. Set ADMIN_EMAIL and ADMIN_INITIAL_PASSWORD to create the first"
                            + " admin.");
            return;
        }
        // The message names the variable, never its value.
        PasswordPolicy.check(properties.adminInitialPassword())
                .ifPresent(violation -> {
                    throw new IllegalStateException(
                            "ADMIN_INITIAL_PASSWORD doesn't meet the password policy: "
                                    + violation);
                });
        EmailAddress email = EmailAddress.of(properties.adminEmail());
        users.save(
                User.newUser(
                        email,
                        passwordEncoder.encode(properties.adminInitialPassword()),
                        "Administrator",
                        Role.ADMIN,
                        Set.of(),
                        clock.instant()));
        log.info("Initial admin created for {}", email);
    }
}
