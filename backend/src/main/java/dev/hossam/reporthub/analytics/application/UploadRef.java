package dev.hossam.reporthub.analytics.application;

import java.time.YearMonth;
import java.util.Objects;

/** The active upload of one site, template and month (BR-01), as analytics needs it. */
public record UploadRef(long uploadId, long templateId, long siteId, YearMonth month) {

    public UploadRef {
        Objects.requireNonNull(month, "month");
    }
}
