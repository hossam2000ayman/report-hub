package dev.hossam.reporthub.datasets.domain;

import static dev.hossam.reporthub.datasets.domain.TemplateFixtures.avgTemp;
import static dev.hossam.reporthub.datasets.domain.TemplateFixtures.date;
import static dev.hossam.reporthub.datasets.domain.TemplateFixtures.humidity;
import static dev.hossam.reporthub.datasets.domain.TemplateFixtures.pctHot;
import static dev.hossam.reporthub.datasets.domain.TemplateFixtures.temperature;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;

import dev.hossam.reporthub.shared.error.FieldProblem;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.Test;

/** Spec F3 §2 edge cases (US-04): every problem reported at once, with its field path. */
class TemplateDefinitionTest {

    private static List<Tuple> problems(List<TemplateColumn> columns, List<KpiDefinition> kpis) {
        try {
            TemplateDefinition.parse("Climate", "المناخ", columns, kpis, Set.of());
        } catch (InvalidTemplateException e) {
            return e.problems().stream().map(p -> tuple(p.column(), p.code())).toList();
        }
        return List.of();
    }

    private static TemplateColumn withKey(TemplateColumn c, String key) {
        return new TemplateColumn(
                c.id(),
                key,
                c.headerEn(),
                c.headerAr(),
                c.type(),
                c.required(),
                c.unit(),
                c.min(),
                c.max());
    }

    private static TemplateColumn withHeaders(TemplateColumn c, String en, String ar) {
        return new TemplateColumn(
                c.id(), c.key(), en, ar, c.type(), c.required(), c.unit(), c.min(), c.max());
    }

    private static TemplateColumn text(String key, String en, String ar) {
        return new TemplateColumn(null, key, en, ar, ColumnType.TEXT, false, null, null, null);
    }

    @Test
    void US04_validClimateTemplatePasses() {
        TemplateDefinition climate = TemplateFixtures.climate();

        assertThat(climate.columns())
                .extracting(TemplateColumn::key)
                .containsExactly("reading_date", "temperature_c", "humidity_pct");
        assertThat(climate.kpis()).hasSize(2);
    }

    @Test
    void US04_textIsTrimmedAndBlankUnitsBecomeNull() {
        TemplateColumn messy =
                new TemplateColumn(
                        null,
                        " notes ",
                        "  Notes ",
                        " ملاحظات ",
                        ColumnType.TEXT,
                        false,
                        "  ",
                        null,
                        null);

        TemplateDefinition parsed =
                TemplateDefinition.parse(
                        " Climate ", " المناخ ", List.of(messy), List.of(), Set.of());

        assertThat(parsed.nameEn()).isEqualTo("Climate");
        TemplateColumn column = parsed.columns().getFirst();
        assertThat(column.key()).isEqualTo("notes");
        assertThat(column.headerEn()).isEqualTo("Notes");
        assertThat(column.unit()).isNull();
    }

    @Test
    void US04_allProblemsReportedAtOnce() {
        TemplateColumn badMinMax =
                new TemplateColumn(
                        null,
                        "temp",
                        "Temp",
                        "حرارة",
                        ColumnType.NUMBER,
                        true,
                        null,
                        new BigDecimal("50"),
                        new BigDecimal("10"));
        KpiDefinition avgOverText =
                new KpiDefinition(
                        null,
                        "avg_note",
                        "Avg note",
                        "متوسط",
                        Aggregation.AVG,
                        "note",
                        null,
                        null,
                        null);
        KpiDefinition pctWithoutLimit =
                new KpiDefinition(
                        null,
                        "pct",
                        "Pct",
                        "نسبة",
                        Aggregation.PCT_OUTSIDE,
                        "temp",
                        null,
                        null,
                        "%");

        assertThat(
                        problems(
                                List.of(
                                        badMinMax,
                                        withKey(text("x", "Notes", "ملاحظات"), "temp"),
                                        text("note", "Note", "ملاحظة")),
                                List.of(avgOverText, pctWithoutLimit)))
                .containsExactlyInAnyOrder(
                        tuple("columns[0].max", "MIN_GREATER_THAN_MAX"),
                        tuple("columns[1].key", "DUPLICATE_KEY"),
                        tuple("kpis[0].columnKey", "NUMBER_COLUMN_REQUIRED"),
                        tuple("kpis[1].rowLimitOp", "ROW_LIMIT_REQUIRED"));
    }

    /** BR-03: a header in one language may not equal another column's header in either language. */
    @Test
    void BR03_headersUniqueAcrossBothLanguagesAfterNormalising() {
        assertThat(
                        problems(
                                List.of(
                                        text("a", "Humidity", "رطوبة"),
                                        text("b", "Other", "  HUMIDITY ")),
                                List.of()))
                .containsExactly(tuple("columns[1].headerAr", "DUPLICATE_HEADER"));
    }

    @Test
    void BR03_englishAndArabicHeaderOfTheSameColumnMayMatch() {
        assertThat(problems(List.of(text("code", "Code", "code")), List.of())).isEmpty();
    }

    /** Threat model: formula injection in the downloaded Excel template. */
    @Test
    void US04_formulaPrefixInHeaderRejected() {
        assertThat(
                        problems(
                                List.of(
                                        text("a", "=HYPERLINK(\"x\")", "أ"),
                                        text("b", "B", "+ب"),
                                        text("c", "-c", "ج"),
                                        text("d", "@d", "د")),
                                List.of()))
                .containsExactly(
                        tuple("columns[0].headerEn", "FORMULA_PREFIX"),
                        tuple("columns[1].headerAr", "FORMULA_PREFIX"),
                        tuple("columns[2].headerEn", "FORMULA_PREFIX"),
                        tuple("columns[3].headerEn", "FORMULA_PREFIX"));
    }

    @Test
    void US04_keyAndCodePatterns() {
        KpiDefinition badCode =
                new KpiDefinition(
                        null,
                        "Avg-Temp",
                        "Avg",
                        "متوسط",
                        Aggregation.AVG,
                        "temperature_c",
                        null,
                        null,
                        null);

        assertThat(problems(List.of(withKey(temperature(), "1temp")), List.of(badCode)))
                .contains(
                        tuple("columns[0].key", "INVALID_KEY"),
                        tuple("kpis[0].code", "INVALID_KEY"));
    }

    @Test
    void US04_minMaxOnlyForNumbers() {
        TemplateColumn textWithMin =
                new TemplateColumn(
                        null,
                        "note",
                        "Note",
                        "ملاحظة",
                        ColumnType.TEXT,
                        false,
                        null,
                        BigDecimal.ONE,
                        null);

        assertThat(problems(List.of(textWithMin), List.of()))
                .containsExactly(tuple("columns[0].min", "MIN_MAX_NUMBER_ONLY"));
    }

    @Test
    void BR10_atMostOneDateColumn() {
        TemplateColumn second =
                new TemplateColumn(
                        null,
                        "due_date",
                        "Due",
                        "الاستحقاق",
                        ColumnType.DATE,
                        false,
                        null,
                        null,
                        null);

        assertThat(problems(List.of(date(), second), List.of()))
                .containsExactly(tuple("columns[1].type", "ONE_DATE_COLUMN"));
    }

    @Test
    void US04_countWorksOnAnyColumn() {
        KpiDefinition countNotes =
                new KpiDefinition(
                        null,
                        "notes",
                        "Notes",
                        "ملاحظات",
                        Aggregation.COUNT,
                        "note",
                        null,
                        null,
                        null);

        assertThat(problems(List.of(text("note", "Note", "ملاحظة")), List.of(countNotes)))
                .isEmpty();
    }

    @Test
    void US04_rowLimitOnlyForPctOutside() {
        KpiDefinition avgWithLimit =
                new KpiDefinition(
                        null,
                        "avg",
                        "Avg",
                        "متوسط",
                        Aggregation.AVG,
                        "temperature_c",
                        CompareOp.GT,
                        BigDecimal.TEN,
                        null);

        assertThat(problems(List.of(temperature()), List.of(avgWithLimit)))
                .containsExactly(tuple("kpis[0].rowLimitOp", "ROW_LIMIT_NOT_ALLOWED"));
    }

    @Test
    void US04_kpiUnknownColumnAndDuplicateCode() {
        KpiDefinition unknown =
                new KpiDefinition(
                        null, "avg_x", "X", "س", Aggregation.AVG, "nope", null, null, null);

        assertThat(
                        problems(
                                List.of(temperature(), humidity()),
                                List.of(avgTemp(), avgTemp(), unknown)))
                .containsExactly(
                        tuple("kpis[1].code", "DUPLICATE_KEY"),
                        tuple("kpis[2].columnKey", "UNKNOWN_COLUMN"));
    }

    @Test
    void US04_limitsOf50ColumnsAnd20Kpis() {
        List<TemplateColumn> columns =
                IntStream.range(0, 51)
                        .mapToObj(i -> text("c" + i, "Col " + i, "عمود " + i))
                        .toList();
        List<KpiDefinition> kpis = new ArrayList<>(Collections.nCopies(21, pctHot()));

        assertThat(problems(columns, kpis))
                .contains(tuple("columns", "TOO_MANY"), tuple("kpis", "TOO_MANY"));
    }

    @Test
    void US04_atLeastOneColumnAndNamesRequired() {
        assertThatThrownBy(() -> TemplateDefinition.parse(" ", "", List.of(), List.of(), Set.of()))
                .isInstanceOfSatisfying(
                        InvalidTemplateException.class,
                        e ->
                                assertThat(e.problems())
                                        .extracting(FieldProblem::column, FieldProblem::code)
                                        .containsExactly(
                                                tuple("nameEn", "REQUIRED"),
                                                tuple("nameAr", "REQUIRED"),
                                                tuple("columns", "REQUIRED")));
    }

    @Test
    void US04_headersAndNamesHaveLengthLimits() {
        assertThat(problems(List.of(withHeaders(temperature(), "x".repeat(81), "ح")), List.of()))
                .containsExactly(tuple("columns[0].headerEn", "TOO_LONG"));
    }
}
