package dev.hossam.reporthub.ingestion.domain;

import java.util.Locale;
import java.util.Optional;

/**
 * Sort order of the uploads list: {@code ?sort=field,asc|desc} (api-conventions). Only these fields
 * are allowed, so a client string never becomes a column name. Default: newest first.
 */
public record UploadSort(Field field, boolean ascending) {

    public static final UploadSort DEFAULT = new UploadSort(Field.UPLOADED_AT, false);

    public enum Field {
        UPLOADED_AT("uploadedAt"),
        MONTH("month"),
        SITE_ID("siteId");

        private final String apiName;

        Field(String apiName) {
            this.apiName = apiName;
        }

        public String apiName() {
            return apiName;
        }
    }

    /** Empty when the value isn't one of the allowed forms (the caller answers 400). */
    public static Optional<UploadSort> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.of(DEFAULT);
        }
        String[] parts = raw.strip().split(",", -1);
        if (parts.length > 2) {
            return Optional.empty();
        }
        Field field = null;
        for (Field f : Field.values()) {
            if (f.apiName.equals(parts[0].strip())) {
                field = f;
            }
        }
        if (field == null) {
            return Optional.empty();
        }
        if (parts.length == 1) {
            return Optional.of(new UploadSort(field, true));
        }
        return switch (parts[1].strip().toLowerCase(Locale.ROOT)) {
            case "asc" -> Optional.of(new UploadSort(field, true));
            case "desc" -> Optional.of(new UploadSort(field, false));
            default -> Optional.empty();
        };
    }
}
