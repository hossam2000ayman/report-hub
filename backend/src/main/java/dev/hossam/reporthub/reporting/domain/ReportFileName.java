package dev.hossam.reporthub.reporting.domain;

import java.text.Normalizer;
import java.time.YearMonth;
import java.util.Locale;

/**
 * Spec F6 §5: {@code report-<slug>-<from>-<to>-<lang>.pdf}. The slug holds only {@code [a-z0-9-]},
 * so the {@code Content-Disposition} header can never be broken by a template name.
 */
public final class ReportFileName {

    private static final int MAX_SLUG = 40;

    private ReportFileName() {}

    public static String of(String templateNameEn, YearMonth from, YearMonth to, String lang) {
        String ascii =
                Normalizer.normalize(templateNameEn, Normalizer.Form.NFKD)
                        .toLowerCase(Locale.ROOT)
                        .replaceAll("[^a-z0-9]+", "-")
                        .replaceAll("(^-+)|(-+$)", "");
        String slug = ascii.isEmpty() ? "template" : ascii;
        if (slug.length() > MAX_SLUG) {
            slug = slug.substring(0, MAX_SLUG).replaceAll("-+$", "");
        }
        return "report-" + slug + "-" + from + "-" + to + "-" + lang + ".pdf";
    }
}
