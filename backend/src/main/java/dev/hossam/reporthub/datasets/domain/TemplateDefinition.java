package dev.hossam.reporthub.datasets.domain;

import dev.hossam.reporthub.shared.error.FieldProblem;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A template as an admin defines it (US-04): names, columns, KPIs and assigned sites, already
 * checked and normalised. {@link #parse} reports <em>every</em> problem at once with its field path
 * (e.g. {@code columns[2].key}), so the editor can show each one next to its input (spec F3 §2).
 */
public record TemplateDefinition(
        String nameEn,
        String nameAr,
        List<TemplateColumn> columns,
        List<KpiDefinition> kpis,
        Set<Long> siteIds) {

    public static final int MAX_NAME = 120;
    public static final int MAX_LABEL = 80;
    public static final int MAX_UNIT = 20;
    public static final int MAX_COLUMNS = 50; // D-9
    public static final int MAX_KPIS = 20; // D-9

    private static final Pattern KEY = Pattern.compile("^[a-z][a-z0-9_]{0,39}$");

    public TemplateDefinition {
        columns = List.copyOf(columns);
        kpis = List.copyOf(kpis);
        siteIds = Set.copyOf(siteIds);
    }

    /**
     * @throws InvalidTemplateException listing every problem
     */
    public static TemplateDefinition parse(
            String nameEn,
            String nameAr,
            List<TemplateColumn> columns,
            List<KpiDefinition> kpis,
            Set<Long> siteIds) {
        Problems problems = new Problems();
        String en = problems.text("nameEn", nameEn, MAX_NAME, true);
        String ar = problems.text("nameAr", nameAr, MAX_NAME, true);
        List<TemplateColumn> cleanColumns =
                columns(columns == null ? List.of() : columns, problems);
        List<KpiDefinition> cleanKpis =
                kpis(kpis == null ? List.of() : kpis, cleanColumns, problems);
        problems.throwIfAny();
        return new TemplateDefinition(
                en, ar, cleanColumns, cleanKpis, siteIds == null ? Set.of() : siteIds);
    }

    private static List<TemplateColumn> columns(List<TemplateColumn> raw, Problems problems) {
        if (raw.isEmpty()) {
            problems.add("columns", "REQUIRED", "A template needs at least one column.");
        } else if (raw.size() > MAX_COLUMNS) {
            problems.add("columns", "TOO_MANY", "At most " + MAX_COLUMNS + " columns.");
        }
        List<TemplateColumn> clean = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        Map<String, Integer> headerOwner = new HashMap<>(); // normalised header → column index
        boolean dateSeen = false;
        for (int i = 0; i < raw.size(); i++) {
            TemplateColumn c = raw.get(i);
            String at = "columns[" + i + "]";
            String key = problems.key(at + ".key", c.key(), keys);
            String headerEn = header(at + ".headerEn", c.headerEn(), i, headerOwner, problems);
            String headerAr = header(at + ".headerAr", c.headerAr(), i, headerOwner, problems);
            String unit = problems.text(at + ".unit", c.unit(), MAX_UNIT, false);
            if (c.type() == null) {
                problems.add(at + ".type", "REQUIRED", "Choose a type.");
            } else if (c.type() == ColumnType.DATE) {
                if (dateSeen) {
                    problems.add(
                            at + ".type",
                            "ONE_DATE_COLUMN",
                            "A template has at most one date column (the reading date, BR-10).");
                }
                dateSeen = true;
            }
            boolean hasLimits = c.min() != null || c.max() != null;
            if (hasLimits && c.type() != null && c.type() != ColumnType.NUMBER) {
                problems.add(
                        at + (c.min() != null ? ".min" : ".max"),
                        "MIN_MAX_NUMBER_ONLY",
                        "Minimum and maximum apply to number columns only.");
            } else if (c.min() != null && c.max() != null && c.min().compareTo(c.max()) > 0) {
                problems.add(at + ".max", "MIN_GREATER_THAN_MAX", "Maximum must be ≥ minimum.");
            }
            clean.add(
                    new TemplateColumn(
                            c.id(),
                            key,
                            headerEn,
                            headerAr,
                            c.type(),
                            c.required(),
                            unit,
                            c.min(),
                            c.max()));
        }
        return clean;
    }

    /** Required, ≤ 80, no formula prefix, unique across both languages of all columns (BR-03). */
    private static String header(
            String field, String raw, int column, Map<String, Integer> owner, Problems problems) {
        String value = problems.text(field, raw, MAX_LABEL, true);
        if (value == null || value.length() > MAX_LABEL) {
            return value;
        }
        if ("=+-@".indexOf(value.charAt(0)) >= 0) {
            // Threat model: a header like =HYPERLINK(...) would run as a formula in Excel.
            problems.add(field, "FORMULA_PREFIX", "A header can't start with =, +, - or @.");
            return value;
        }
        Integer first = owner.putIfAbsent(HeaderName.normalize(value), column);
        if (first != null && first != column) {
            problems.add(
                    field,
                    "DUPLICATE_HEADER",
                    "Another column already uses this header (in English or Arabic).");
        }
        return value;
    }

    private static List<KpiDefinition> kpis(
            List<KpiDefinition> raw, List<TemplateColumn> columns, Problems problems) {
        if (raw.size() > MAX_KPIS) {
            problems.add("kpis", "TOO_MANY", "At most " + MAX_KPIS + " KPIs.");
        }
        Map<String, TemplateColumn> byKey = new HashMap<>();
        for (TemplateColumn column : columns) {
            if (column.key() != null) {
                byKey.putIfAbsent(column.key(), column);
            }
        }
        List<KpiDefinition> clean = new ArrayList<>();
        Set<String> codes = new HashSet<>();
        for (int i = 0; i < raw.size(); i++) {
            KpiDefinition k = raw.get(i);
            String at = "kpis[" + i + "]";
            String code = problems.key(at + ".code", k.code(), codes);
            String nameEn = problems.text(at + ".nameEn", k.nameEn(), MAX_LABEL, true);
            String nameAr = problems.text(at + ".nameAr", k.nameAr(), MAX_LABEL, true);
            String unit = problems.text(at + ".unit", k.unit(), MAX_UNIT, false);
            String columnKey = k.columnKey() == null ? null : k.columnKey().strip();
            TemplateColumn column = columnKey == null ? null : byKey.get(columnKey);
            if (column == null) {
                problems.add(
                        at + ".columnKey",
                        "UNKNOWN_COLUMN",
                        "Choose one of this template's columns.");
            }
            if (k.aggregation() == null) {
                problems.add(at + ".aggregation", "REQUIRED", "Choose a calculation.");
            } else {
                if (column != null
                        && k.aggregation().needsNumberColumn()
                        && column.type() != ColumnType.NUMBER) {
                    problems.add(
                            at + ".columnKey",
                            "NUMBER_COLUMN_REQUIRED",
                            "This calculation needs a number column.");
                }
                boolean hasLimit = k.rowLimitOp() != null || k.rowLimitValue() != null;
                boolean fullLimit = k.rowLimitOp() != null && k.rowLimitValue() != null;
                if (k.aggregation() == Aggregation.PCT_OUTSIDE && !fullLimit) {
                    problems.add(
                            at + ".rowLimitOp",
                            "ROW_LIMIT_REQUIRED",
                            "Set the row limit, e.g. greater than 30.");
                } else if (k.aggregation() != Aggregation.PCT_OUTSIDE && hasLimit) {
                    problems.add(
                            at + ".rowLimitOp",
                            "ROW_LIMIT_NOT_ALLOWED",
                            "Only \"% of rows outside a limit\" has a row limit.");
                }
            }
            clean.add(
                    new KpiDefinition(
                            k.id(),
                            code,
                            nameEn,
                            nameAr,
                            k.aggregation(),
                            columnKey,
                            k.rowLimitOp(),
                            k.rowLimitValue(),
                            unit));
        }
        return clean;
    }

    /** Collects problems in order; small helpers for the repeated checks. */
    private static final class Problems {
        private final List<FieldProblem> list = new ArrayList<>();

        void add(String field, String code, String message) {
            list.add(new FieldProblem(field, code, message));
        }

        /** Trimmed text; blank = null. Required and length rules as asked. */
        String text(String field, String raw, int max, boolean required) {
            String value = raw == null || raw.isBlank() ? null : raw.strip();
            if (value == null && required) {
                add(field, "REQUIRED", "This field is required.");
            } else if (value != null && value.length() > max) {
                add(field, "TOO_LONG", "At most " + max + " characters.");
            }
            return value;
        }

        /** A column key or KPI code: pattern, unique within its list. */
        String key(String field, String raw, Set<String> seen) {
            String value = raw == null ? null : raw.strip();
            if (value == null || !KEY.matcher(value).matches()) {
                add(
                        field,
                        "INVALID_KEY",
                        "Lower-case letters, digits and _, starting with a letter (e.g. temperature_c).");
            } else if (!seen.add(value)) {
                add(field, "DUPLICATE_KEY", "Another item already uses this key.");
            }
            return value;
        }

        void throwIfAny() {
            if (!list.isEmpty()) {
                throw new InvalidTemplateException(list);
            }
        }
    }
}
