package dev.hossam.reporthub.sites.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.hossam.reporthub.shared.error.FieldProblem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Spec F2 §2 edge cases and D-1: site input rules, all problems reported at once. */
class SiteDraftTest {

    @Test
    void US03_codeIsTrimmedAndUpperCased() {
        assertThat(SiteCode.of(" wh-14 ").value()).isEqualTo("WH-14");
    }

    @ParameterizedTest
    @ValueSource(strings = {"W", "WH_14", "WH 14", "مستودع", "ABCDEFGHIJKLMNOPQRSTU", ""})
    void US03_codeOutsidePatternRejected(String raw) {
        assertThatThrownBy(() -> SiteCode.of(raw)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void US03_validDraftIsNormalised() {
        SiteDraft draft = SiteDraft.parse(" wh-14 ", " Warehouse 14 ", " مستودع 14 ", "  ", true);

        assertThat(draft.code().value()).isEqualTo("WH-14");
        assertThat(draft.nameEn()).isEqualTo("Warehouse 14");
        assertThat(draft.nameAr()).isEqualTo("مستودع 14");
        assertThat(draft.city()).isNull(); // blank city = no city
        assertThat(draft.active()).isTrue();
    }

    @Test
    void US03_everyProblemIsReportedTogether() {
        assertThatThrownBy(() -> SiteDraft.parse("w", " ", "x".repeat(121), "c".repeat(81), true))
                .isInstanceOfSatisfying(
                        InvalidSiteException.class,
                        e ->
                                assertThat(e.problems())
                                        .extracting(FieldProblem::column, FieldProblem::code)
                                        .containsExactly(
                                                org.assertj.core.groups.Tuple.tuple(
                                                        "code", "INVALID_CODE"),
                                                org.assertj.core.groups.Tuple.tuple(
                                                        "nameEn", "REQUIRED"),
                                                org.assertj.core.groups.Tuple.tuple(
                                                        "nameAr", "TOO_LONG"),
                                                org.assertj.core.groups.Tuple.tuple(
                                                        "city", "TOO_LONG")));
    }
}
