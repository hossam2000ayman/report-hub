package dev.hossam.reporthub.datasets.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import dev.hossam.reporthub.shared.error.FieldProblem;
import java.math.BigDecimal;
import java.util.List;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.Test;

/** BR-03 header normalising (spec F3 D-7) and the BR-11 column lock (D-1). */
class HeaderNameAndLockTest {

    @Test
    void BR03_normalizeTrimsCollapsesLowerCases() {
        assertThat(HeaderName.normalize("  Temperature   (°C) ")).isEqualTo("temperature (°c)");
        assertThat(HeaderName.normalize("TEMPERATURE (°C)"))
                .isEqualTo(HeaderName.normalize("temperature  (°c)"));
    }

    /** Unicode NFC: the same Arabic or accented text typed two ways compares equal. */
    @Test
    void BR03_normalizeUsesNfc() {
        String composed = "\u00e9t\u00e9"; // été as single characters
        String decomposed = "e\u0301te\u0301"; // e + combining accent

        assertThat(HeaderName.normalize(composed)).isEqualTo(HeaderName.normalize(decomposed));
    }

    @Test
    void BR03_tabsAndNonBreakingSpacesCountAsSpaces() {
        assertThat(HeaderName.normalize("Humidity\t(%)")).isEqualTo("humidity (%)");
        assertThat(HeaderName.normalize("Humidity\u00a0(%)")).isEqualTo("humidity (%)");
    }

    private static TemplateColumn stored(long id, String key, ColumnType type, String unit) {
        return new TemplateColumn(id, key, key, key, type, true, unit, null, null);
    }

    private static List<Tuple> lockProblems(
            List<TemplateColumn> stored, List<TemplateColumn> requested) {
        return ColumnLock.diff(stored, requested).stream()
                .map(p -> tuple(p.column(), p.code()))
                .toList();
    }

    private final List<TemplateColumn> stored =
            List.of(
                    stored(1, "reading_date", ColumnType.DATE, null),
                    stored(2, "temp", ColumnType.NUMBER, "°C"));

    @Test
    void BR11_labelsMinMaxRequiredAndOrderMayChange() {
        TemplateColumn relabelled =
                new TemplateColumn(
                        2L,
                        "temp",
                        "Temperature",
                        "الحرارة",
                        ColumnType.NUMBER,
                        false,
                        "°C",
                        BigDecimal.ONE,
                        BigDecimal.TEN);

        assertThat(ColumnLock.diff(stored, List.of(relabelled, stored.getFirst()))).isEmpty();
    }

    @Test
    void BR11_addRemoveRetypeRekeyAndUnitAreLocked() {
        List<TemplateColumn> requested =
                List.of(
                        new TemplateColumn(
                                2L, "temp_c", "t", "t", ColumnType.TEXT, true, "°F", null, null),
                        new TemplateColumn(
                                null,
                                "extra",
                                "Extra",
                                "إضافي",
                                ColumnType.TEXT,
                                false,
                                null,
                                null,
                                null));

        assertThat(lockProblems(stored, requested))
                .containsExactly(
                        tuple("columns[0].key", "LOCKED"),
                        tuple("columns[0].type", "LOCKED"),
                        tuple("columns[0].unit", "LOCKED"),
                        tuple("columns[1]", "LOCKED"),
                        tuple("columns", "LOCKED"));
    }

    @Test
    void BR11_problemsExplainWhichColumn() {
        List<FieldProblem> problems = ColumnLock.diff(stored, List.of(stored.getLast()));

        assertThat(problems)
                .singleElement()
                .satisfies(p -> {
                    assertThat(p.column()).isEqualTo("columns");
                    assertThat(p.message()).contains("reading_date");
                });
    }
}
