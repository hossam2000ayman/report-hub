package dev.hossam.reporthub.demo;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.ingestion.domain.RawCell;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Spec F5 §6: the demo data is fixed by its seed, fits its template and tells its story. */
class DemoStoryTest {

    private static final YearMonth JULY = YearMonth.of(2026, 7);
    private static final DemoStory STORY = new DemoStory(2026, 96);

    private static List<List<RawCell>> climate(String site, YearMonth month) {
        List<List<RawCell>> rows = new ArrayList<>();
        STORY.climateRows(site, month, false)
                .accept((rowNo, cells) -> rows.add(List.copyOf(cells)));
        return rows;
    }

    private static double avgTemperature(List<List<RawCell>> rows) {
        return rows.stream()
                .skip(1)
                .mapToDouble(
                        r -> ((RawCell.Numeric) r.get(1)).decimal().orElseThrow().doubleValue())
                .average()
                .orElseThrow();
    }

    @Test
    void F52_sameSeedSameRows() {
        List<String> first = climate("WH-07", JULY).stream().map(r -> r.toString()).toList();
        List<String> again = climate("WH-07", JULY).stream().map(r -> r.toString()).toList();

        assertThat(first).isEqualTo(again);
        assertThat(climate("WH-08", JULY)).isNotEqualTo(climate("WH-07", JULY));
    }

    @Test
    void F52_climateRowsFitTheTemplate() {
        List<List<RawCell>> rows = climate("WH-01", JULY);

        assertThat(rows.getFirst())
                .containsExactly(
                        RawCell.text("Date"),
                        RawCell.text("Temperature (°C)"),
                        RawCell.text("Humidity (%)"));
        assertThat(rows).hasSize(1 + 31 * 96); // ~3,000 readings a month
        for (List<RawCell> row : rows.subList(1, rows.size())) {
            LocalDate date = ((RawCell.ExcelDate) row.get(0)).date();
            assertThat(YearMonth.from(date)).isEqualTo(JULY); // BR-10
            BigDecimal t = ((RawCell.Numeric) row.get(1)).decimal().orElseThrow();
            BigDecimal h = ((RawCell.Numeric) row.get(2)).decimal().orElseThrow();
            assertThat(t).isBetween(new BigDecimal("-30"), new BigDecimal("70"));
            assertThat(h).isBetween(BigDecimal.ZERO, new BigDecimal("100"));
            assertThat(t.scale()).isLessThanOrEqualTo(1);
        }
    }

    @Test
    void F52_heatWaveSitesAreHotterInSummer() {
        double hot = avgTemperature(climate("WH-07", JULY));
        double normal = avgTemperature(climate("WH-01", JULY));
        double winter = avgTemperature(climate("WH-07", YearMonth.of(2026, 1)));

        assertThat(hot - normal).isGreaterThan(3);
        assertThat(hot).isGreaterThan(33); // above the critical limit of the demo threshold
        assertThat(winter).isLessThan(22);
    }

    @Test
    void F52_faultySensorVersionReadsHigher() {
        List<List<RawCell>> faulty = new ArrayList<>();
        STORY.climateRows("WH-03", JULY, true)
                .accept((rowNo, cells) -> faulty.add(List.copyOf(cells)));

        assertThat(avgTemperature(faulty) - avgTemperature(climate("WH-03", JULY)))
                .isGreaterThan(3);
    }

    @Test
    void F52_salesHasOneRowPerDay() {
        List<List<RawCell>> rows = new ArrayList<>();
        STORY.salesRows("BR-02", YearMonth.of(2026, 2)).accept((n, c) -> rows.add(List.copyOf(c)));

        assertThat(rows).hasSize(1 + 28);
        assertThat(rows.getFirst())
                .containsExactly(
                        RawCell.text("Date"),
                        RawCell.text("Invoices"),
                        RawCell.text("Revenue (EGP)"),
                        RawCell.text("Returns"));
    }

    @Test
    void F52_storyNamesTheMissingSites() {
        assertThat(DemoStory.MISSING_LAST_MONTH).containsExactly("WH-11", "WH-12");
        assertThat(DemoStory.WAREHOUSES).hasSize(13);
        assertThat(DemoStory.BRANCHES).hasSize(5);
    }
}
