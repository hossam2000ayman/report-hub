package dev.hossam.reporthub.datasets.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

/** The spec's Climate template (spec F3 §2), as building blocks for tests. */
public final class TemplateFixtures {

    private TemplateFixtures() {}

    public static TemplateColumn date() {
        return new TemplateColumn(
                null, "reading_date", "Date", "التاريخ", ColumnType.DATE, true, null, null, null);
    }

    public static TemplateColumn temperature() {
        return new TemplateColumn(
                null,
                "temperature_c",
                "Temperature (°C)",
                "درجة الحرارة (°م)",
                ColumnType.NUMBER,
                true,
                "°C",
                new BigDecimal("-30"),
                new BigDecimal("70"));
    }

    public static TemplateColumn humidity() {
        return new TemplateColumn(
                null,
                "humidity_pct",
                "Humidity (%)",
                "الرطوبة (%)",
                ColumnType.NUMBER,
                true,
                "%",
                BigDecimal.ZERO,
                new BigDecimal("100"));
    }

    public static KpiDefinition avgTemp() {
        return new KpiDefinition(
                null,
                "avg_temp",
                "Avg temperature",
                "متوسط الحرارة",
                Aggregation.AVG,
                "temperature_c",
                null,
                null,
                "°C");
    }

    public static KpiDefinition pctHot() {
        return new KpiDefinition(
                null,
                "pct_temp_hot",
                "% readings above 30 °C",
                "نسبة القراءات فوق 30",
                Aggregation.PCT_OUTSIDE,
                "temperature_c",
                CompareOp.GT,
                new BigDecimal("30"),
                "%");
    }

    public static TemplateDefinition climate() {
        return TemplateDefinition.parse(
                "Climate",
                "المناخ",
                List.of(date(), temperature(), humidity()),
                List.of(avgTemp(), pctHot()),
                Set.of());
    }
}
