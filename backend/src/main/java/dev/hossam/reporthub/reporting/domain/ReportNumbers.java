package dev.hossam.reporthub.reporting.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/**
 * Spec F6 §3 / F5 D-7: the same text as the dashboard's {@code utils/numbers.ts}: Latin digits in
 * both languages, at most 2 decimals ({@code HALF_UP}, like {@code Intl.NumberFormat}), trailing
 * zeros dropped, {@code ,} between thousands.
 */
public final class ReportNumbers {

    private ReportNumbers() {}

    public static String format(BigDecimal value) {
        BigDecimal rounded = value.setScale(2, RoundingMode.HALF_UP);
        if (rounded.signum() == 0) {
            rounded = BigDecimal.ZERO; // no "-0"
        }
        // a new DecimalFormat per call: it isn't thread-safe
        DecimalFormat format =
                new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.ROOT));
        format.setRoundingMode(RoundingMode.HALF_UP);
        return format.format(rounded);
    }

    /** "22.5 °C"; shown inside {@code dir="ltr"} so Arabic text can't flip it (spike rule 1). */
    public static String withUnit(BigDecimal value, String unit) {
        String number = format(value);
        return unit == null || unit.isBlank() ? number : number + " " + unit;
    }
}
