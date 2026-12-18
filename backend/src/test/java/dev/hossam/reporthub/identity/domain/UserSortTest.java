package dev.hossam.reporthub.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** Paging rules (api-conventions): {@code ?sort=field,asc|desc}, a fixed list of fields. */
class UserSortTest {

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    void US16_defaultIsDisplayNameAscending(String raw) {
        assertThat(UserSort.parse(raw)).contains(UserSort.DEFAULT);
        assertThat(UserSort.DEFAULT).isEqualTo(new UserSort(UserSort.Field.DISPLAY_NAME, true));
    }

    @ParameterizedTest
    @CsvSource({
        "'email',              EMAIL,        true",
        "'email,desc',         EMAIL,        false",
        "'createdAt,asc',      CREATED_AT,   true",
        "'displayName,DESC',   DISPLAY_NAME, false",
    })
    void US16_knownFieldsAndDirections(String raw, UserSort.Field field, boolean ascending) {
        assertThat(UserSort.parse(raw)).contains(new UserSort(field, ascending));
    }

    /** Only listed fields: never pass a client string to the database as a column name. */
    @ParameterizedTest
    @ValueSource(strings = {"passwordHash", "email,sideways", "email,asc,extra", "role;drop"})
    void US16_unknownSortIsRejected(String raw) {
        assertThat(UserSort.parse(raw)).isEmpty();
    }
}
