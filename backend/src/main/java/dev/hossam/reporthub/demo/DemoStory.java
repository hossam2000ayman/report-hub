package dev.hossam.reporthub.demo;

import dev.hossam.reporthub.datasets.domain.Aggregation;
import dev.hossam.reporthub.datasets.domain.ColumnType;
import dev.hossam.reporthub.datasets.domain.CompareOp;
import dev.hossam.reporthub.datasets.domain.KpiDefinition;
import dev.hossam.reporthub.datasets.domain.TemplateColumn;
import dev.hossam.reporthub.ingestion.domain.RawCell;
import dev.hossam.reporthub.ingestion.domain.RowSink;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.function.Consumer;

/**
 * The demo data of spec F5 §6, pure and repeatable: the same seed gives the same numbers on every
 * reset. The story: summer heat waves at WH-07 and WH-02, WH-11 and WH-12 missing last month, and
 * one month of WH-03 uploaded twice (a faulty sensor, then the corrected file).
 */
final class DemoStory {

    /** code, English name, Arabic name, city. */
    record SiteSpec(String code, String nameEn, String nameAr, String city) {}

    static final List<SiteSpec> WAREHOUSES =
            List.of(
                    new SiteSpec("WH-01", "Nasr City warehouse", "مستودع مدينة نصر", "Cairo"),
                    new SiteSpec("WH-02", "Obour warehouse", "مستودع العبور", "Cairo"),
                    new SiteSpec("WH-03", "6th of October warehouse", "مستودع 6 أكتوبر", "Giza"),
                    new SiteSpec("WH-04", "Sheikh Zayed warehouse", "مستودع الشيخ زايد", "Giza"),
                    new SiteSpec(
                            "WH-05", "Borg El Arab warehouse", "مستودع برج العرب", "Alexandria"),
                    new SiteSpec("WH-06", "Amreya warehouse", "مستودع العامرية", "Alexandria"),
                    new SiteSpec(
                            "WH-07",
                            "10th of Ramadan warehouse",
                            "مستودع العاشر من رمضان",
                            "Sharqia"),
                    new SiteSpec(
                            "WH-08", "Sadat City warehouse", "مستودع مدينة السادات", "Menoufia"),
                    new SiteSpec("WH-09", "Port Said warehouse", "مستودع بورسعيد", "Port Said"),
                    new SiteSpec("WH-10", "Ismailia warehouse", "مستودع الإسماعيلية", "Ismailia"),
                    new SiteSpec("WH-11", "Suez warehouse", "مستودع السويس", "Suez"),
                    new SiteSpec("WH-12", "Tanta warehouse", "مستودع طنطا", "Gharbia"),
                    new SiteSpec("WH-13", "Mansoura warehouse", "مستودع المنصورة", "Dakahlia"));

    static final List<SiteSpec> BRANCHES =
            List.of(
                    new SiteSpec("BR-01", "Downtown branch", "فرع وسط البلد", "Cairo"),
                    new SiteSpec("BR-02", "Heliopolis branch", "فرع مصر الجديدة", "Cairo"),
                    new SiteSpec("BR-03", "Maadi branch", "فرع المعادي", "Cairo"),
                    new SiteSpec("BR-04", "Smouha branch", "فرع سموحة", "Alexandria"),
                    new SiteSpec("BR-05", "Dokki branch", "فرع الدقي", "Giza"));

    /** Summer heat waves (June to August). */
    static final Set<String> HEAT_WAVE = Set.of("WH-07", "WH-02");

    /** No upload for the last complete month (BR-13 "missing"). */
    static final List<String> MISSING_LAST_MONTH = List.of("WH-11", "WH-12");

    /** This site's month (last complete month − 2) is uploaded twice. */
    static final String TWO_VERSIONS = "WH-03";

    /** Coastal sites are more humid. */
    private static final Set<String> COASTAL = Set.of("WH-05", "WH-06", "WH-09", "WH-11");

    private static final BigDecimal SENSOR_FAULT = new BigDecimal("4.5");

    private final long seed;
    private final int readingsPerDay;

    /**
     * @param readingsPerDay 96 = every 15 minutes (≈ 3,000 a month, spec F5 §6); tests use fewer
     */
    DemoStory(long seed, int readingsPerDay) {
        if (readingsPerDay < 1 || readingsPerDay > 1_000) {
            throw new IllegalArgumentException("readingsPerDay must be 1–1000");
        }
        this.seed = seed;
        this.readingsPerDay = readingsPerDay;
    }

    int readingsPerDay() {
        return readingsPerDay;
    }

    // ---- templates ----

    static List<TemplateColumn> climateColumns() {
        return List.of(
                new TemplateColumn(
                        null,
                        "reading_date",
                        "Date",
                        "التاريخ",
                        ColumnType.DATE,
                        true,
                        null,
                        null,
                        null),
                new TemplateColumn(
                        null,
                        "temperature_c",
                        "Temperature (°C)",
                        "درجة الحرارة (°م)",
                        ColumnType.NUMBER,
                        true,
                        "°C",
                        new BigDecimal("-30"),
                        new BigDecimal("70")),
                new TemplateColumn(
                        null,
                        "humidity_pct",
                        "Humidity (%)",
                        "الرطوبة (%)",
                        ColumnType.NUMBER,
                        true,
                        "%",
                        BigDecimal.ZERO,
                        new BigDecimal("100")));
    }

    static List<KpiDefinition> climateKpis() {
        return List.of(
                kpi(
                        "avg_temp",
                        "Avg temperature",
                        "متوسط الحرارة",
                        Aggregation.AVG,
                        "temperature_c",
                        "°C"),
                kpi(
                        "max_temp",
                        "Max temperature",
                        "أعلى حرارة",
                        Aggregation.MAX,
                        "temperature_c",
                        "°C"),
                new KpiDefinition(
                        null,
                        "pct_temp_hot",
                        "% readings above 30 °C",
                        "نسبة القراءات فوق 30 °م",
                        Aggregation.PCT_OUTSIDE,
                        "temperature_c",
                        CompareOp.GT,
                        new BigDecimal("30"),
                        "%"),
                kpi(
                        "avg_humidity",
                        "Avg humidity",
                        "متوسط الرطوبة",
                        Aggregation.AVG,
                        "humidity_pct",
                        "%"),
                new KpiDefinition(
                        null,
                        "pct_humidity_low",
                        "% readings below 30 % humidity",
                        "نسبة القراءات تحت 30 % رطوبة",
                        Aggregation.PCT_OUTSIDE,
                        "humidity_pct",
                        CompareOp.LT,
                        new BigDecimal("30"),
                        "%"));
    }

    static List<TemplateColumn> salesColumns() {
        return List.of(
                new TemplateColumn(
                        null,
                        "sale_date",
                        "Date",
                        "التاريخ",
                        ColumnType.DATE,
                        true,
                        null,
                        null,
                        null),
                number("invoices", "Invoices", "الفواتير", null),
                number("revenue_egp", "Revenue (EGP)", "الإيرادات (جنيه)", "EGP"),
                number("returns", "Returns", "المرتجعات", null));
    }

    static List<KpiDefinition> salesKpis() {
        return List.of(
                kpi(
                        "total_revenue",
                        "Total revenue",
                        "إجمالي الإيرادات",
                        Aggregation.SUM,
                        "revenue_egp",
                        "EGP"),
                kpi(
                        "total_invoices",
                        "Total invoices",
                        "إجمالي الفواتير",
                        Aggregation.SUM,
                        "invoices",
                        null),
                new KpiDefinition(
                        null,
                        "pct_return_days",
                        "% days with returns",
                        "نسبة الأيام التي بها مرتجعات",
                        Aggregation.PCT_OUTSIDE,
                        "returns",
                        CompareOp.GT,
                        BigDecimal.ZERO,
                        "%"));
    }

    /** kpi code → direction, warning, critical (inserted before the uploads, spec F5 §6). */
    record Limit(String kpiCode, String direction, String warning, String critical) {}

    static final List<Limit> LIMITS =
            List.of(
                    new Limit("avg_temp", "ABOVE", "30", "33"),
                    new Limit("max_temp", "ABOVE", "38", "42"),
                    new Limit("pct_temp_hot", "ABOVE", "25", "50"),
                    new Limit("avg_humidity", "BELOW", "40", "30"),
                    new Limit("pct_return_days", "ABOVE", "45", "60"));

    // ---- rows ----

    /**
     * Readings of one warehouse-month: header first, then {@code readingsPerDay} rows a day. The
     * returned generator gives the same rows every time it runs (the upload reads them twice).
     *
     * @param faultySensor the first, wrong version of the {@link #TWO_VERSIONS} month
     */
    Consumer<RowSink> climateRows(String siteCode, YearMonth month, boolean faultySensor) {
        int siteIndex = index(WAREHOUSES, siteCode);
        return sink -> {
            SplittableRandom random = random(siteCode, month);
            int rowNo = 1;
            sink.accept(
                    rowNo++,
                    List.of(
                            RawCell.text("Date"),
                            RawCell.text("Temperature (°C)"),
                            RawCell.text("Humidity (%)")));
            double seasonal = 24.5 - 7 * Math.cos(2 * Math.PI * (month.getMonthValue() - 1.5) / 12);
            double siteOffset = (siteIndex % 5) * 0.6 - 1.2;
            boolean heatWave =
                    HEAT_WAVE.contains(siteCode)
                            && month.getMonthValue() >= 6
                            && month.getMonthValue() <= 8;
            double humidBase = COASTAL.contains(siteCode) ? 66 : 52;
            for (int day = 1; day <= month.lengthOfMonth(); day++) {
                LocalDate date = month.atDay(day);
                double dayDrift = random.nextGaussian() * 1.2;
                for (int r = 0; r < readingsPerDay; r++) {
                    double hour = 24.0 * r / readingsPerDay;
                    double temp =
                            seasonal
                                    + siteOffset
                                    + dayDrift
                                    + 3 * Math.sin(2 * Math.PI * (hour - 9) / 24)
                                    + random.nextGaussian() * 0.8
                                    + (heatWave ? 5.5 : 0);
                    double humidity = humidBase - (temp - 24) * 1.4 + random.nextGaussian() * 4;
                    BigDecimal t = round(clamp(temp, -30, 70));
                    if (faultySensor) {
                        t = t.add(SENSOR_FAULT);
                    }
                    if (!sink.accept(
                            rowNo++,
                            List.of(
                                    RawCell.date(date),
                                    RawCell.numeric(t.toPlainString()),
                                    RawCell.numeric(
                                            round(clamp(humidity, 5, 98)).toPlainString())))) {
                        return;
                    }
                }
            }
        };
    }

    /** One row a day for a branch: invoices, revenue and returns. */
    Consumer<RowSink> salesRows(String siteCode, YearMonth month) {
        int siteIndex = index(BRANCHES, siteCode);
        return sink -> {
            SplittableRandom random = random(siteCode, month);
            int rowNo = 1;
            sink.accept(
                    rowNo++,
                    List.of(
                            RawCell.text("Date"),
                            RawCell.text("Invoices"),
                            RawCell.text("Revenue (EGP)"),
                            RawCell.text("Returns")));
            double size = 1 + siteIndex * 0.15;
            double ramadanLike =
                    month.getMonthValue() == 3 || month.getMonthValue() == 4 ? 1.25 : 1;
            for (int day = 1; day <= month.lengthOfMonth(); day++) {
                LocalDate date = month.atDay(day);
                double weekday = date.getDayOfWeek() == DayOfWeek.FRIDAY ? 0.6 : 1;
                int invoices =
                        (int)
                                Math.max(
                                        5,
                                        Math.round(
                                                (120 + random.nextGaussian() * 25)
                                                        * size
                                                        * weekday
                                                        * ramadanLike));
                double ticket = 260 + random.nextGaussian() * 30;
                BigDecimal revenue =
                        BigDecimal.valueOf(invoices * ticket).setScale(2, RoundingMode.HALF_UP);
                double returnChance = siteCode.equals("BR-04") ? 0.62 : 0.38;
                int returns = random.nextDouble() < returnChance ? 1 + random.nextInt(4) : 0;
                if (!sink.accept(
                        rowNo++,
                        List.of(
                                RawCell.date(date),
                                RawCell.numeric(String.valueOf(invoices)),
                                RawCell.numeric(revenue.toPlainString()),
                                RawCell.numeric(String.valueOf(returns))))) {
                    return;
                }
            }
        };
    }

    /** A rough file size for the upload record (a CSV of these rows would be about this big). */
    long approximateBytes(YearMonth month, boolean climate) {
        long rows = (long) month.lengthOfMonth() * (climate ? readingsPerDay : 1);
        return Math.max(64, rows * (climate ? 22 : 34));
    }

    private SplittableRandom random(String siteCode, YearMonth month) {
        long mix = seed;
        for (byte b : (siteCode + "|" + month).getBytes(java.nio.charset.StandardCharsets.UTF_8)) {
            mix = mix * 31 + b;
        }
        return new SplittableRandom(mix);
    }

    private static int index(List<SiteSpec> sites, String code) {
        for (int i = 0; i < sites.size(); i++) {
            if (sites.get(i).code().equals(code)) {
                return i;
            }
        }
        throw new IllegalArgumentException("Not a demo site: " + code);
    }

    private static BigDecimal round(double value) {
        return BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static KpiDefinition kpi(
            String code,
            String en,
            String ar,
            Aggregation aggregation,
            String column,
            String unit) {
        return new KpiDefinition(null, code, en, ar, aggregation, column, null, null, unit);
    }

    private static TemplateColumn number(String key, String en, String ar, String unit) {
        return new TemplateColumn(
                null, key, en, ar, ColumnType.NUMBER, true, unit, BigDecimal.ZERO, null);
    }

    static List<String> warehouseCodes() {
        List<String> codes = new ArrayList<>();
        WAREHOUSES.forEach(s -> codes.add(s.code()));
        return codes;
    }
}
