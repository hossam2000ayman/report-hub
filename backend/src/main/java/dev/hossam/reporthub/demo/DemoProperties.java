package dev.hossam.reporthub.demo;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code reporthub.demo.*} (spec F5 §6). The password comes from {@code DEMO_PASSWORD}; empty = no
 * seed.
 *
 * @param readingsPerDay 96 = every 15 minutes (≈ 936,000 rows in all); tests use fewer
 * @param randomSeed fixed, so every reset gives the same numbers
 */
@ConfigurationProperties("reporthub.demo")
record DemoProperties(
        @DefaultValue("true") boolean seed,
        String password,
        @DefaultValue("96") int readingsPerDay,
        @DefaultValue("2026") long randomSeed) {

    boolean hasPassword() {
        return password != null && !password.isBlank();
    }

    /** A record's default toString would print the password. */
    @Override
    public String toString() {
        return "DemoProperties[seed=" + seed + ", readingsPerDay=" + readingsPerDay + "]";
    }
}
