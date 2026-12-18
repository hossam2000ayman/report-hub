package dev.hossam.reporthub.identity.domain;

import java.util.Locale;
import java.util.Optional;

/**
 * Sort order of the users list: {@code ?sort=field,asc|desc} (api-conventions). Only the listed
 * fields are allowed, so a client string never becomes a database column name.
 */
public record UserSort(Field field, boolean ascending) {

    public static final UserSort DEFAULT = new UserSort(Field.DISPLAY_NAME, true);

    public enum Field {
        DISPLAY_NAME("displayName"),
        EMAIL("email"),
        CREATED_AT("createdAt");

        private final String apiName;

        Field(String apiName) {
            this.apiName = apiName;
        }

        public String apiName() {
            return apiName;
        }
    }

    /** Empty when the value isn't one of the allowed forms (the caller answers 400). */
    public static Optional<UserSort> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.of(DEFAULT);
        }
        String[] parts = raw.strip().split(",", -1);
        if (parts.length > 2) {
            return Optional.empty();
        }
        Optional<Field> field = fieldNamed(parts[0].strip());
        if (field.isEmpty()) {
            return Optional.empty();
        }
        if (parts.length == 1) {
            return Optional.of(new UserSort(field.get(), true));
        }
        return switch (parts[1].strip().toLowerCase(Locale.ROOT)) {
            case "asc" -> Optional.of(new UserSort(field.get(), true));
            case "desc" -> Optional.of(new UserSort(field.get(), false));
            default -> Optional.empty();
        };
    }

    private static Optional<Field> fieldNamed(String apiName) {
        for (Field field : Field.values()) {
            if (field.apiName.equals(apiName)) {
                return Optional.of(field);
            }
        }
        return Optional.empty();
    }
}
