package dev.hossam.reporthub.analytics.domain;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;

/**
 * BR-13: "missing uploads" is about the last <em>complete</em> month of the period. The current
 * month isn't over, so a site that hasn't uploaded it yet isn't late.
 */
public final class MissingUploads {

    private MissingUploads() {}

    /** BR-07: the month it is now in the company's time zone (not the server's). */
    public static YearMonth currentMonth(Instant now, ZoneId companyZone) {
        return YearMonth.from(now.atZone(companyZone));
    }

    /**
     * @return {@code min(to, current − 1)}, or null if that is before the period starts ("No
     *     complete month in this period")
     */
    public static YearMonth lastCompleteMonth(Period period, YearMonth currentMonth) {
        YearMonth lastComplete = currentMonth.minusMonths(1);
        YearMonth month = period.to().isBefore(lastComplete) ? period.to() : lastComplete;
        return month.isBefore(period.from()) ? null : month;
    }
}
