package dev.hossam.reporthub.ingestion.domain;

import java.time.Instant;
import java.time.YearMonth;

/** One stored version of a site / template / month file (contract {@code Upload}, US-08). */
public record Upload(
        long id,
        long siteId,
        long templateId,
        YearMonth month,
        int version,
        Status status,
        String fileName,
        long fileSize,
        int rowCount,
        long uploadedById,
        Instant uploadedAt) {

    /** BR-01: one ACTIVE version per site, template and month; the older ones are SUPERSEDED. */
    public enum Status {
        ACTIVE,
        SUPERSEDED
    }
}
