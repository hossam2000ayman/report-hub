package dev.hossam.reporthub.analytics.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.hossam.reporthub.analytics.domain.Period.InvalidPeriodException;
import dev.hossam.reporthub.analytics.domain.Period.Violation;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

/** Spec F5 §2 period rules (D-3), BR-07 and BR-13. */
class PeriodAndMissingTest {

    private static final YearMonth NOV = YearMonth.of(2026, 11);

    private static Iterable<Violation> violations(String from, String to) {
        try {
            Period.parse(from, to, NOV);
        } catch (InvalidPeriodException e) {
            return e.violations();
        }
        throw new AssertionError("expected the period to be refused");
    }

    @Test
    void US10_validPeriod() {
        Period period = Period.parse("2025-11", " 2026-10 ", NOV);

        assertThat(period.from()).isEqualTo(YearMonth.of(2025, 11));
        assertThat(period.to()).isEqualTo(YearMonth.of(2026, 10));
        assertThat(period.months()).isEqualTo(12);
        assertThat(period.contains(YearMonth.of(2026, 1))).isTrue();
        assertThat(period.contains(NOV)).isFalse();
    }

    @Test
    void US10_requiredAndFormat() {
        assertThat(violations(null, "2026-13"))
                .containsExactly(new Violation("from", "REQUIRED"), new Violation("to", "INVALID"));
        assertThat(violations("2026-1", ""))
                .containsExactly(new Violation("from", "INVALID"), new Violation("to", "REQUIRED"));
    }

    @Test
    void US10_fromAfterToIsRefusedOnFrom() {
        assertThat(violations("2026-10", "2026-09"))
                .containsExactly(new Violation("from", "FROM_AFTER_TO"));
    }

    @Test
    void US10_atMost36Months() {
        assertThat(Period.parse("2023-12", "2026-11", NOV).months()).isEqualTo(36);
        assertThat(violations("2023-11", "2026-11"))
                .containsExactly(new Violation("to", "PERIOD_TOO_LONG"));
    }

    @Test
    void US10_futureMonthIsRefused() {
        assertThat(Period.parse("2026-11", "2026-11", NOV).to()).isEqualTo(NOV); // current: fine
        assertThat(violations("2026-11", "2026-12"))
                .containsExactly(new Violation("to", "FUTURE_MONTH"));
    }

    @Test
    void US10_violationsReachTheException() {
        assertThatThrownBy(() -> Period.parse("x", "y", NOV))
                .isInstanceOf(InvalidPeriodException.class)
                .hasMessageContaining("from")
                .hasMessageContaining("INVALID");
    }

    @Test
    void BR13_lastCompleteMonthIsBeforeCurrentMonth() {
        Period period = Period.parse("2026-01", "2026-11", NOV);

        assertThat(MissingUploads.lastCompleteMonth(period, NOV)).isEqualTo(YearMonth.of(2026, 10));
        // a period that ends earlier: its own last month
        assertThat(MissingUploads.lastCompleteMonth(Period.parse("2026-01", "2026-06", NOV), NOV))
                .isEqualTo(YearMonth.of(2026, 6));
    }

    @Test
    void BR13_noCompleteMonthInPeriodIsNull() {
        assertThat(MissingUploads.lastCompleteMonth(Period.parse("2026-11", "2026-11", NOV), NOV))
                .isNull();
    }

    @Test
    void BR07_currentMonthUsesCompanyTimeZone() {
        // 23:30 UTC on 31 October is already 1 November in Cairo
        Instant lateOctoberUtc = Instant.parse("2026-10-31T23:30:00Z");

        assertThat(MissingUploads.currentMonth(lateOctoberUtc, ZoneId.of("Africa/Cairo")))
                .isEqualTo(NOV);
        assertThat(MissingUploads.currentMonth(lateOctoberUtc, ZoneId.of("UTC")))
                .isEqualTo(YearMonth.of(2026, 10));
    }
}
