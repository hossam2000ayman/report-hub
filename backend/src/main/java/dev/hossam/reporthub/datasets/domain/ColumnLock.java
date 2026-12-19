package dev.hossam.reporthub.datasets.domain;

import dev.hossam.reporthub.shared.error.FieldProblem;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * BR-11: once a template has uploads, its columns are locked (spec F3 D-1). Locked: the set of
 * columns, each column's {@code key} (the stored rows' JSONB key), {@code type} and {@code unit} (a
 * unit change would change what stored numbers mean). Free: headers, required, min/max and order.
 */
public final class ColumnLock {

    private ColumnLock() {}

    /**
     * @param stored the template's saved columns
     * @param requested the columns of the update, in their new order (ids of existing columns set)
     * @return one {@code LOCKED} problem per forbidden change; empty = allowed
     */
    public static List<FieldProblem> diff(
            List<TemplateColumn> stored, List<TemplateColumn> requested) {
        Map<Long, TemplateColumn> byId =
                stored.stream().collect(Collectors.toMap(TemplateColumn::id, Function.identity()));
        List<FieldProblem> problems = new ArrayList<>();
        Set<Long> kept = new HashSet<>();
        for (int i = 0; i < requested.size(); i++) {
            TemplateColumn wanted = requested.get(i);
            String at = "columns[" + i + "]";
            TemplateColumn current = wanted.id() == null ? null : byId.get(wanted.id());
            if (current == null) {
                problems.add(
                        locked(
                                at,
                                "Columns can't be added after the first upload; copy it as a new template."));
                continue;
            }
            kept.add(current.id());
            if (!Objects.equals(current.key(), wanted.key())) {
                problems.add(locked(at + ".key", "The key can't change after the first upload."));
            }
            if (current.type() != wanted.type()) {
                problems.add(locked(at + ".type", "The type can't change after the first upload."));
            }
            if (!Objects.equals(current.unit(), wanted.unit())) {
                problems.add(locked(at + ".unit", "The unit can't change after the first upload."));
            }
        }
        for (TemplateColumn column : stored) {
            if (!kept.contains(column.id())) {
                problems.add(
                        locked(
                                "columns",
                                "Column '"
                                        + column.key()
                                        + "' can't be removed after the first upload."));
            }
        }
        return problems;
    }

    private static FieldProblem locked(String field, String message) {
        return new FieldProblem(field, "LOCKED", message);
    }
}
