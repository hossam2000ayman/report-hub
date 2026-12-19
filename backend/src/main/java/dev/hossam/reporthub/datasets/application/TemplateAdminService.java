package dev.hossam.reporthub.datasets.application;

import dev.hossam.reporthub.audit.application.AuditService;
import dev.hossam.reporthub.datasets.domain.ColumnLock;
import dev.hossam.reporthub.datasets.domain.InvalidTemplateException;
import dev.hossam.reporthub.datasets.domain.KpiDefinition;
import dev.hossam.reporthub.datasets.domain.Template;
import dev.hossam.reporthub.datasets.domain.TemplateColumn;
import dev.hossam.reporthub.datasets.domain.TemplateDefinition;
import dev.hossam.reporthub.datasets.domain.TemplateRepository;
import dev.hossam.reporthub.shared.error.ApiException;
import dev.hossam.reporthub.shared.error.ErrorCode;
import dev.hossam.reporthub.shared.error.FieldProblem;
import dev.hossam.reporthub.sites.application.SiteQueries;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Admin defines and changes templates (US-04). Each change is one transaction holding the template
 * row lock (spec F3 D-6), with its audit entry (BR-09). Locked templates keep their columns
 * (BR-11); KPI changes on them publish {@link TemplateKpisChanged} so stored values are
 * recalculated (D-2).
 */
@Service
public class TemplateAdminService {

    private final TemplateRepository templates;
    private final SiteQueries siteQueries;
    private final AuditService audit;
    private final ApplicationEventPublisher events;

    public TemplateAdminService(
            TemplateRepository templates,
            SiteQueries siteQueries,
            AuditService audit,
            ApplicationEventPublisher events) {
        this.templates = templates;
        this.siteQueries = siteQueries;
        this.audit = audit;
        this.events = events;
    }

    /** What an admin sends (contract {@code TemplateInput}). */
    public record TemplateInput(
            String nameEn,
            String nameAr,
            List<TemplateColumn> columns,
            List<KpiDefinition> kpis,
            Set<Long> siteIds) {}

    @Transactional
    public Template create(long actorId, TemplateInput input) {
        TemplateDefinition definition = parse(input);
        List<FieldProblem> problems = new ArrayList<>();
        unknownIds(definition, Set.of(), Set.of(), problems);
        checkSites(definition.siteIds(), Set.of(), problems);
        throwIfAny(problems);
        if (templates.nameTaken(definition.nameEn(), definition.nameAr(), null)) {
            throw duplicateName();
        }
        Template created;
        try {
            created = templates.insert(definition);
        } catch (DataIntegrityViolationException e) {
            throw duplicateName(); // another admin used the name at the same moment
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("nameEn", created.nameEn());
        details.put("columns", created.columns().stream().map(TemplateColumn::key).toList());
        details.put("kpis", created.kpis().stream().map(KpiDefinition::code).toList());
        details.put("siteIds", created.siteIds().stream().sorted().toList());
        audit.record(actorId, "TEMPLATE_CREATED", "TEMPLATE", created.id(), details);
        return created;
    }

    @Transactional
    public Template update(long actorId, long templateId, TemplateInput input) {
        Template current =
                templates
                        .lockById(templateId)
                        .orElseThrow(
                                () -> new ApiException(ErrorCode.NOT_FOUND, "Template not found."));
        TemplateDefinition definition = parse(input);
        List<FieldProblem> problems = new ArrayList<>();
        unknownIds(
                definition,
                ids(current.columns(), TemplateColumn::id),
                ids(current.kpis(), KpiDefinition::id),
                problems);
        checkSites(definition.siteIds(), current.siteIds(), problems);
        throwIfAny(problems);
        if (current.locked()) {
            List<FieldProblem> locked = ColumnLock.diff(current.columns(), definition.columns());
            if (!locked.isEmpty()) {
                throw new ApiException(
                        ErrorCode.TEMPLATE_LOCKED,
                        "Columns can't change after the first upload. Copy it as a new template.",
                        locked);
            }
        }
        if (templates.nameTaken(definition.nameEn(), definition.nameAr(), templateId)) {
            throw duplicateName();
        }

        Map<String, Object> changes = changes(current, definition);
        if (changes.isEmpty()) {
            return current;
        }
        Template updated;
        try {
            updated = templates.update(templateId, definition);
        } catch (DataIntegrityViolationException e) {
            throw duplicateName();
        }
        audit.record(actorId, "TEMPLATE_UPDATED", "TEMPLATE", templateId, changes);
        if (current.locked()) {
            Set<Long> recalculate = kpisToRecalculate(current, updated);
            if (!recalculate.isEmpty()) {
                events.publishEvent(new TemplateKpisChanged(templateId, recalculate));
            }
        }
        return updated;
    }

    private static TemplateDefinition parse(TemplateInput input) {
        try {
            return TemplateDefinition.parse(
                    input.nameEn(), input.nameAr(), input.columns(), input.kpis(), input.siteIds());
        } catch (InvalidTemplateException e) {
            throw new ApiException(
                    ErrorCode.VALIDATION_FAILED, "The template has problems.", e.problems());
        }
    }

    /** An id must belong to this template's own columns/KPIs (never another template's). */
    private static void unknownIds(
            TemplateDefinition definition,
            Set<Long> columnIds,
            Set<Long> kpiIds,
            List<FieldProblem> problems) {
        List<TemplateColumn> columns = definition.columns();
        for (int i = 0; i < columns.size(); i++) {
            Long id = columns.get(i).id();
            if (id != null && !columnIds.contains(id)) {
                problems.add(unknownId("columns[" + i + "].id"));
            }
        }
        List<KpiDefinition> kpis = definition.kpis();
        for (int i = 0; i < kpis.size(); i++) {
            Long id = kpis.get(i).id();
            if (id != null && !kpiIds.contains(id)) {
                problems.add(unknownId("kpis[" + i + "].id"));
            }
        }
    }

    /** Newly assigned sites must exist and be active; already assigned ones may stay (BR-13). */
    private void checkSites(Set<Long> wanted, Set<Long> current, List<FieldProblem> problems) {
        Set<Long> added = new HashSet<>(wanted);
        added.removeAll(current);
        if (added.isEmpty()) {
            return;
        }
        Set<Long> bad = siteQueries.unknownOrInactive(added);
        if (!bad.isEmpty()) {
            problems.add(
                    new FieldProblem(
                            "siteIds",
                            "UNKNOWN_OR_INACTIVE_SITE",
                            "These sites don't exist or are deactivated: "
                                    + bad.stream().sorted().toList()));
        }
    }

    /** A short summary for the audit log: what was added, removed or changed. */
    private static Map<String, Object> changes(Template current, TemplateDefinition wanted) {
        Map<String, Object> changes = new LinkedHashMap<>();
        if (!current.nameEn().equals(wanted.nameEn())
                || !current.nameAr().equals(wanted.nameAr())) {
            changes.put(
                    "names",
                    Map.of(
                            "old", List.of(current.nameEn(), current.nameAr()),
                            "new", List.of(wanted.nameEn(), wanted.nameAr())));
        }
        Map<Long, TemplateColumn> oldColumns = byId(current.columns(), TemplateColumn::id);
        List<String> addedColumns = new ArrayList<>();
        List<String> changedColumns = new ArrayList<>();
        Set<Long> keptColumns = new HashSet<>();
        for (int i = 0; i < wanted.columns().size(); i++) {
            TemplateColumn column = wanted.columns().get(i);
            TemplateColumn old = column.id() == null ? null : oldColumns.get(column.id());
            if (old == null) {
                addedColumns.add(column.key());
            } else {
                keptColumns.add(old.id());
                if (!sameColumn(old, column) || current.columns().indexOf(old) != i) {
                    changedColumns.add(column.key());
                }
            }
        }
        List<String> removedColumns =
                current.columns().stream()
                        .filter(c -> !keptColumns.contains(c.id()))
                        .map(TemplateColumn::key)
                        .toList();
        put(changes, "columnsAdded", addedColumns);
        put(changes, "columnsRemoved", removedColumns);
        put(changes, "columnsChanged", changedColumns);

        Map<Long, KpiDefinition> oldKpis = byId(current.kpis(), KpiDefinition::id);
        List<String> addedKpis = new ArrayList<>();
        List<String> changedKpis = new ArrayList<>();
        Set<Long> keptKpis = new HashSet<>();
        for (KpiDefinition kpi : wanted.kpis()) {
            KpiDefinition old = kpi.id() == null ? null : oldKpis.get(kpi.id());
            if (old == null) {
                addedKpis.add(kpi.code());
            } else {
                keptKpis.add(old.id());
                if (!sameKpi(old, kpi)) {
                    changedKpis.add(kpi.code());
                }
            }
        }
        List<String> removedKpis =
                current.kpis().stream()
                        .filter(k -> !keptKpis.contains(k.id()))
                        .map(KpiDefinition::code)
                        .toList();
        put(changes, "kpisAdded", addedKpis);
        put(changes, "kpisRemoved", removedKpis);
        put(changes, "kpisChanged", changedKpis);

        Set<Long> sitesAdded = new HashSet<>(wanted.siteIds());
        sitesAdded.removeAll(current.siteIds());
        Set<Long> sitesRemoved = new HashSet<>(current.siteIds());
        sitesRemoved.removeAll(wanted.siteIds());
        put(changes, "sitesAdded", sitesAdded.stream().sorted().toList());
        put(changes, "sitesRemoved", sitesRemoved.stream().sorted().toList());
        return changes;
    }

    /** KPIs whose values change: new ones, or a new aggregation, column or row limit. */
    private static Set<Long> kpisToRecalculate(Template before, Template after) {
        Map<Long, KpiDefinition> old = byId(before.kpis(), KpiDefinition::id);
        return after.kpis().stream()
                .filter(k -> {
                    KpiDefinition was = old.get(k.id());
                    return was == null
                            || was.aggregation() != k.aggregation()
                            || !Objects.equals(was.columnKey(), k.columnKey())
                            || was.rowLimitOp() != k.rowLimitOp()
                            || !sameNumber(was.rowLimitValue(), k.rowLimitValue());
                })
                .map(KpiDefinition::id)
                .collect(Collectors.toSet());
    }

    private static boolean sameColumn(TemplateColumn a, TemplateColumn b) {
        return Objects.equals(a.key(), b.key())
                && Objects.equals(a.headerEn(), b.headerEn())
                && Objects.equals(a.headerAr(), b.headerAr())
                && a.type() == b.type()
                && a.required() == b.required()
                && Objects.equals(a.unit(), b.unit())
                && sameNumber(a.min(), b.min())
                && sameNumber(a.max(), b.max());
    }

    private static boolean sameKpi(KpiDefinition a, KpiDefinition b) {
        return Objects.equals(a.code(), b.code())
                && Objects.equals(a.nameEn(), b.nameEn())
                && Objects.equals(a.nameAr(), b.nameAr())
                && a.aggregation() == b.aggregation()
                && Objects.equals(a.columnKey(), b.columnKey())
                && a.rowLimitOp() == b.rowLimitOp()
                && sameNumber(a.rowLimitValue(), b.rowLimitValue())
                && Objects.equals(a.unit(), b.unit());
    }

    /** 10 and 10.0 are the same limit (BigDecimal.equals would say no). */
    private static boolean sameNumber(BigDecimal a, BigDecimal b) {
        return a == null ? b == null : b != null && a.compareTo(b) == 0;
    }

    private static <T> Map<Long, T> byId(List<T> items, Function<T, Long> id) {
        return items.stream().collect(Collectors.toMap(id, Function.identity()));
    }

    private static <T> Set<Long> ids(List<T> items, Function<T, Long> id) {
        return items.stream().map(id).collect(Collectors.toSet());
    }

    private static void put(Map<String, Object> changes, String key, List<?> values) {
        if (!values.isEmpty()) {
            changes.put(key, values);
        }
    }

    private static void throwIfAny(List<FieldProblem> problems) {
        if (!problems.isEmpty()) {
            throw new ApiException(
                    ErrorCode.VALIDATION_FAILED, "The template has problems.", problems);
        }
    }

    private static FieldProblem unknownId(String field) {
        return new FieldProblem(field, "UNKNOWN_ID", "This item doesn't belong to this template.");
    }

    private static ApiException duplicateName() {
        return new ApiException(ErrorCode.DUPLICATE, "Another template already uses this name.");
    }
}
