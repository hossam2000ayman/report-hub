package dev.hossam.reporthub.shared.time;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * One {@link Clock} for the whole app, so tests can use a fixed time instead of the real one
 * (docs/test-strategy.md: no flaky time-based tests).
 */
@Configuration
class ClockConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
