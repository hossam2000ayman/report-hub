package dev.hossam.reporthub.ingestion.domain;

import dev.hossam.reporthub.datasets.domain.HeaderLanguage;
import dev.hossam.reporthub.datasets.domain.HeaderName;
import dev.hossam.reporthub.datasets.domain.TemplateColumn;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * BR-03: each file header names exactly one template column, in English or Arabic, matched with the
 * same normaliser the template editor uses (spec F3 D-7). Every problem is reported at once:
 * missing columns, unknown headers and duplicates (spec F4 D-5).
 */
public final class HeaderMatcher {

    private HeaderMatcher() {}

    /**
     * The column under one file position.
     *
     * @param fileHeader the header as the file wrote it (trimmed): errors use the file's words
     */
    public record Slot(TemplateColumn column, String fileHeader) {}

    /**
     * @param slots one entry per file position; {@code null} where the header cell is blank or
     *     refused
     * @param language the language most matched headers used; names the missing columns
     */
    public record Match(List<Slot> slots, HeaderLanguage language, List<UploadProblem> problems) {
        public Match {
            slots = Collections.unmodifiableList(new ArrayList<>(slots));
            problems = List.copyOf(problems);
        }
    }

    private record Known(TemplateColumn column, HeaderLanguage language) {}

    public static Match match(List<TemplateColumn> columns, int rowNo, List<RawCell> header) {
        Map<String, Known> known = new HashMap<>();
        for (TemplateColumn column : columns) {
            known.putIfAbsent(
                    HeaderName.normalize(column.headerEn()), new Known(column, HeaderLanguage.EN));
            known.putIfAbsent(
                    HeaderName.normalize(column.headerAr()), new Known(column, HeaderLanguage.AR));
        }

        List<Slot> slots = new ArrayList<>(header.size());
        List<UploadProblem> inFileOrder = new ArrayList<>();
        Set<String> matchedKeys = new HashSet<>();
        int english = 0;
        int arabic = 0;
        for (RawCell cell : header) {
            String written = cell == null ? "" : cell.display().strip();
            String normalized = HeaderName.normalize(written);
            Known hit = normalized.isEmpty() ? null : known.get(normalized);
            if (normalized.isEmpty()) {
                slots.add(null); // a blank header cell; values under it are reported per row
            } else if (hit == null) {
                inFileOrder.add(
                        problem(rowNo, written, "HEADER_UNKNOWN", "column isn't in the template"));
                slots.add(null);
            } else if (!matchedKeys.add(hit.column().key())) {
                inFileOrder.add(
                        problem(rowNo, written, "HEADER_DUPLICATE", "column appears twice"));
                slots.add(null);
            } else {
                slots.add(new Slot(hit.column(), written));
                if (hit.language() == HeaderLanguage.AR) {
                    arabic++;
                } else {
                    english++;
                }
            }
        }

        HeaderLanguage language = arabic > english ? HeaderLanguage.AR : HeaderLanguage.EN;
        List<UploadProblem> problems = new ArrayList<>();
        for (TemplateColumn column : columns) {
            if (!matchedKeys.contains(column.key())) {
                problems.add(
                        problem(
                                rowNo,
                                language.header(column),
                                "HEADER_MISSING",
                                "column is missing"));
            }
        }
        problems.addAll(inFileOrder);
        return new Match(slots, language, problems);
    }

    private static UploadProblem problem(int rowNo, String column, String code, String message) {
        return new UploadProblem(rowNo, column, code, message, null);
    }
}
