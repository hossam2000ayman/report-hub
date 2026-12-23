package dev.hossam.reporthub.demo;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code reporthub.demo.*} (spec F5 §6, H3). {@code DEMO_PASSWORD} is the public password of the
 * uploader and viewer accounts (shown on the sign-in page); empty = no seed. The admin has its own
 * secret, {@code DEMO_ADMIN_PASSWORD}, never published: visitors of the public demo are not admins
 * (security review H3). Without it the admin gets a random password nobody knows.
 *
 * @param resetAt the nightly reset time, shown in the banner (the cron below must match)
 * @param readingsPerDay 96 = every 15 minutes (≈ 936,000 rows in all); tests use fewer
 * @param randomSeed fixed, so every reset gives the same numbers
 */
@ConfigurationProperties("reporthub.demo")
record DemoProperties(
        @DefaultValue("true") boolean seed,
        String password,
        String adminPassword,
        @DefaultValue("96") int readingsPerDay,
        @DefaultValue("2026") long randomSeed,
        @DefaultValue("03:00") String resetAt) {

    boolean hasPassword() {
        return password != null && !password.isBlank();
    }

    boolean hasAdminPassword() {
        return adminPassword != null && !adminPassword.isBlank();
    }

    /** A record's default toString would print the passwords. */
    @Override
    public String toString() {
        return "DemoProperties[seed=" + seed + ", readingsPerDay=" + readingsPerDay + "]";
    }
}
