package dev.hossam.reporthub.reporting.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.YearMonth;
import org.junit.jupiter.api.Test;

/** Spec F6 §3: the PDF writes numbers exactly like the dashboard, and names files predictably. */
class ReportRulesTest {

    @Test
    void US12_numberFormatSameAsDashboard() {
        // the same cases as frontend/src/__tests__/dashboardFilters.spec.ts (utils/numbers)
        assertThat(ReportNumbers.format(new BigDecimal("12345.678"))).isEqualTo("12,345.68");
        assertThat(ReportNumbers.format(new BigDecimal("22.5000"))).isEqualTo("22.5");
        assertThat(ReportNumbers.format(new BigDecimal("20.0000"))).isEqualTo("20");
        assertThat(ReportNumbers.format(new BigDecimal("1200"))).isEqualTo("1,200");
        assertThat(ReportNumbers.format(new BigDecimal("-0.005"))).isEqualTo("-0.01");
        assertThat(ReportNumbers.format(new BigDecimal("0.004"))).isEqualTo("0");
    }

    @Test
    void US12_valueWithUnit() {
        assertThat(ReportNumbers.withUnit(new BigDecimal("22.5"), "°C")).isEqualTo("22.5 °C");
        assertThat(ReportNumbers.withUnit(new BigDecimal("1200"), null)).isEqualTo("1,200");
    }

    @Test
    void US12_fileNameFromTemplatePeriodAndLanguage() {
        assertThat(
                        ReportFileName.of(
                                "Climate", YearMonth.of(2025, 11), YearMonth.of(2026, 10), "ar"))
                .isEqualTo("report-climate-2025-11-2026-10-ar.pdf");
        assertThat(
                        ReportFileName.of(
                                "Branch  Sales / 2026!",
                                YearMonth.of(2026, 1),
                                YearMonth.of(2026, 1),
                                "en"))
                .isEqualTo("report-branch-sales-2026-2026-01-2026-01-en.pdf");
        // a name with no Latin letters still gives a safe file name
        assertThat(ReportFileName.of("المناخ", YearMonth.of(2026, 1), YearMonth.of(2026, 2), "ar"))
                .isEqualTo("report-template-2026-01-2026-02-ar.pdf");
    }
}
