package dev.hossam.reporthub.ingestion.application;

import dev.hossam.reporthub.analytics.application.KpiAlert;
import dev.hossam.reporthub.analytics.application.KpiService;
import dev.hossam.reporthub.analytics.application.UploadRef;
import dev.hossam.reporthub.audit.application.AuditService;
import dev.hossam.reporthub.datasets.application.TemplateLocks;
import dev.hossam.reporthub.datasets.application.TemplateQueries;
import dev.hossam.reporthub.datasets.domain.Template;
import dev.hossam.reporthub.datasets.domain.TemplateColumn;
import dev.hossam.reporthub.ingestion.domain.ParsedRow;
import dev.hossam.reporthub.ingestion.domain.RawCell;
import dev.hossam.reporthub.ingestion.domain.RowSink;
import dev.hossam.reporthub.ingestion.domain.SpreadsheetReader;
import dev.hossam.reporthub.ingestion.domain.UnreadableFileException;
import dev.hossam.reporthub.ingestion.domain.Upload;
import dev.hossam.reporthub.ingestion.domain.UploadFileName;
import dev.hossam.reporthub.ingestion.domain.UploadProblem;
import dev.hossam.reporthub.ingestion.domain.UploadReport;
import dev.hossam.reporthub.ingestion.domain.UploadRepository;
import dev.hossam.reporthub.ingestion.domain.UploadRepository.NewUpload;
import dev.hossam.reporthub.ingestion.domain.UploadValidator;
import dev.hossam.reporthub.ingestion.domain.UploadValidator.Format;
import dev.hossam.reporthub.shared.error.ApiException;
import dev.hossam.reporthub.shared.error.ErrorCode;
import dev.hossam.reporthub.shared.error.FieldProblem;
import dev.hossam.reporthub.shared.security.Roles;
import dev.hossam.reporthub.shared.security.SignedInUser;
import dev.hossam.reporthub.sites.application.CompanySettingsService;
import dev.hossam.reporthub.sites.application.SiteQueries;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.modulith.NamedInterface;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * US-06 / US-07 / US-08: one file for one site, template and month, all or nothing (BR-02). The
 * checks run in the order of spec F4 §3; the file is read twice (D-2): pass 1 validates without
 * touching the database, pass 2 validates again against the locked template while storing, in one
 * short transaction.
 */
@Service
@NamedInterface("upload")
public class UploadService {

    private static final Logger log = LoggerFactory.getLogger(UploadService.class);
    private static final Pattern MONTH = Pattern.compile("\\d{4}-(0[1-9]|1[0-2])");
    private static final int BATCH = 1_000;

    private final SiteQueries sites;
    private final CompanySettingsService company;
    private final TemplateQueries templates;
    private final TemplateLocks locks;
    private final SpreadsheetReader reader;
    private final UploadRepository uploads;
    private final KpiService kpis;
    private final AuditService audit;
    private final UploadGate gate;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final Duration checkTimeLimit;

    public UploadService(
            SiteQueries sites,
            CompanySettingsService company,
            TemplateQueries templates,
            TemplateLocks locks,
            SpreadsheetReader reader,
            UploadRepository uploads,
            KpiService kpis,
            AuditService audit,
            UploadGate gate,
            Clock clock,
            PlatformTransactionManager transactions,
            @Value("${reporthub.uploads.check-time-limit:60s}") Duration checkTimeLimit) {
        this.sites = sites;
        this.company = company;
        this.templates = templates;
        this.locks = locks;
        this.reader = reader;
        this.uploads = uploads;
        this.kpis = kpis;
        this.audit = audit;
        this.gate = gate;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactions);
        this.checkTimeLimit = checkTimeLimit;
    }

    /** The form fields as sent (contract {@code createUpload}); checked here, in order. */
    public record UploadForm(String siteId, String templateId, String month) {}

    /** The uploaded file, without any web types. */
    public interface UploadFile {
        String originalName();

        long size();

        void copyTo(Path target) throws IOException;
    }

    /** What a 201 answers (contract {@code UploadResult}). */
    public record Accepted(Upload upload, boolean replacedPrevious, List<KpiAlert> alerts) {}

    public Accepted accept(SignedInUser user, UploadForm form, UploadFile file) {
        Checked checked = check(user, form, file != null);
        String fileName = UploadFileName.clean(file.originalName());
        CheckDeadline deadline = CheckDeadline.in(checkTimeLimit);
        try (UploadGate.Permit permit = gate.enter(user.id())) {
            Path temp = Files.createTempFile("reporthub-upload-", ".tmp"); // owner-only on POSIX
            try {
                file.copyTo(temp);
                // 9. file type (and, for xlsx, one checked copy that both passes read)
                try (SpreadsheetReader.Prepared prepared = reader.prepare(temp, fileName)) {
                    return checkAndStore(
                            user,
                            checked,
                            fileName,
                            file.size(),
                            prepared.format(),
                            prepared::read,
                            deadline);
                }
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (UnreadableFileException e) {
            throw unreadable(e);
        } catch (CheckDeadline.Exceeded e) {
            log.info(
                    "Upload stopped: checking took longer than {} (site {}, template {})",
                    checkTimeLimit,
                    checked.siteId(),
                    checked.templateId());
            throw unreadable(
                    new UnreadableFileException(UnreadableFileException.Reason.TOO_MUCH_DATA));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Spec F5 D-2 (demo seed, ADR-009): rows built in memory go through exactly the checks, lock,
     * supersede, batch insert, KPIs and audit of a file upload; only reading a file is skipped. Not
     * reachable over HTTP.
     *
     * @param rows header first, then the data rows; called twice (pass 1 and 2) and must give the
     *     same rows both times
     * @param approximateSize stored as the file size (1 B to 10 MB, V6)
     */
    public Accepted acceptRows(
            SignedInUser user,
            UploadForm form,
            String fileName,
            long approximateSize,
            Consumer<RowSink> rows) {
        Checked checked = check(user, form, true);
        CheckDeadline deadline = CheckDeadline.in(checkTimeLimit);
        try (UploadGate.Permit permit = gate.enter(user.id())) {
            return checkAndStore(
                    user,
                    checked,
                    UploadFileName.clean(fileName),
                    approximateSize,
                    Format.XLSX, // typed cells, like a workbook
                    rows::accept,
                    deadline);
        } catch (UnreadableFileException e) {
            throw unreadable(e);
        }
    }

    /**
     * Where the rows of one upload come from. It is read twice (pass 1 and pass 2) and must give
     * the same rows both times.
     */
    @FunctionalInterface
    interface RowSource {
        void read(RowSink sink) throws UnreadableFileException;
    }

    /** Checks 3–7 of spec F4 §3 passed: the form is valid and the user may upload here. */
    private record Checked(long siteId, long templateId, YearMonth month, Template template) {}

    private Checked check(SignedInUser user, UploadForm form, boolean hasFile) {
        // 3. form fields, month not in the future (D-6)
        List<FieldProblem> problems = new ArrayList<>();
        Long siteId = id("siteId", form.siteId(), problems);
        Long templateId = id("templateId", form.templateId(), problems);
        YearMonth month = month(form.month(), problems);
        if (!hasFile) {
            problems.add(new FieldProblem("file", "REQUIRED", "Choose a file."));
        }
        if (!problems.isEmpty()) {
            throw new ApiException(
                    ErrorCode.VALIDATION_FAILED, "Some fields are invalid.", problems);
        }
        // 4. site access (BR-05): an unknown site looks like an unassigned one to non-admins
        if (!Roles.ADMIN.equals(user.roleName()) && !user.siteIds().contains(siteId)) {
            throw new ApiException(ErrorCode.SITE_NOT_ASSIGNED, "You can't upload for this site.");
        }
        // 5. site active (BR-08); 6. template exists; 7. template assigned to the site (F3 D-4)
        sites.requireActive(siteId);
        Template template = templates.find(templateId);
        if (!templates.isAssigned(templateId, siteId)) {
            throw new ApiException(
                    ErrorCode.TEMPLATE_NOT_ASSIGNED, "This template isn't assigned to this site.");
        }
        return new Checked(siteId, templateId, month, template);
    }

    /** 10. pass 1: headers, then rows, no database; 11. pass 2 in one transaction. */
    private Accepted checkAndStore(
            SignedInUser user,
            Checked checked,
            String fileName,
            long fileSize,
            Format format,
            RowSource rows,
            CheckDeadline deadline)
            throws UnreadableFileException {
        UploadReport first =
                validate(
                        rows,
                        format,
                        checked.template().columns(),
                        checked.month(),
                        null,
                        deadline);
        if (!first.valid()) {
            throw rejected(first, checked.siteId(), checked.templateId(), checked.month());
        }
        // 11. pass 2: lock, supersede, insert, KPIs, audit, commit
        Target target =
                new Target(
                        user.id(),
                        checked.siteId(),
                        checked.templateId(),
                        checked.month(),
                        fileName,
                        fileSize,
                        format);
        return tx.execute(status -> store(target, rows, first, deadline));
    }

    private record Target(
            long userId,
            long siteId,
            long templateId,
            YearMonth month,
            String fileName,
            long fileSize,
            Format format) {}

    private Accepted store(Target t, RowSource rows, UploadReport first, CheckDeadline deadline) {
        Template locked =
                locks.lockForUpload(t.templateId()); // BR-11; serialises same-template uploads
        // re-checked under the lock: the site may have been deactivated, or the template unassigned
        // (template updates take the same lock), while pass 1 ran
        sites.requireActive(t.siteId());
        if (!locked.siteIds().contains(t.siteId())) {
            throw new ApiException(
                    ErrorCode.TEMPLATE_NOT_ASSIGNED, "This template isn't assigned to this site.");
        }
        Optional<Upload> previous = uploads.findActive(t.siteId(), t.templateId(), t.month());
        int version = uploads.nextVersion(t.siteId(), t.templateId(), t.month());
        previous.ifPresent(p -> uploads.supersede(p.id()));
        Upload created =
                uploads.insert(
                        new NewUpload(
                                t.siteId(),
                                t.templateId(),
                                t.month(),
                                version,
                                t.fileName(),
                                t.fileSize(),
                                first.rowCount(),
                                t.userId()));

        // validated again against the locked definition: the columns may have changed after pass 1
        UploadReport second;
        try {
            second =
                    validate(rows, t.format(), locked.columns(), t.month(), created.id(), deadline);
        } catch (UnreadableFileException e) {
            throw unreadable(e);
        }
        if (!second.valid()) {
            throw rejected(second, t.siteId(), t.templateId(), t.month()); // rolls everything back
        }
        if (second.rowCount() != created.rowCount()) {
            uploads.updateRowCount(created.id(), second.rowCount());
        }

        List<KpiAlert> alerts =
                kpis.recalculateUpload(
                        new UploadRef(created.id(), t.templateId(), t.siteId(), t.month()));
        Map<String, Object> details = new LinkedHashMap<>(); // never cell values (BR-09)
        details.put("siteId", t.siteId());
        details.put("templateId", t.templateId());
        details.put("month", t.month().toString());
        details.put("version", version);
        details.put("rowCount", second.rowCount());
        details.put("fileName", t.fileName());
        details.put("fileSize", t.fileSize());
        details.put("replacedUploadId", previous.map(Upload::id).orElse(null));
        audit.record(
                t.userId(),
                previous.isPresent() ? "UPLOAD_REPLACED" : "UPLOAD_ACCEPTED",
                "UPLOAD",
                created.id(),
                details);
        log.info(
                "Upload {} accepted: site {}, template {}, month {}, version {}, {} rows",
                created.id(),
                t.siteId(),
                t.templateId(),
                t.month(),
                version,
                second.rowCount());
        Upload stored =
                second.rowCount() == created.rowCount()
                        ? created
                        : new Upload(
                                created.id(),
                                created.siteId(),
                                created.templateId(),
                                created.month(),
                                created.version(),
                                created.status(),
                                created.fileName(),
                                created.fileSize(),
                                second.rowCount(),
                                created.uploadedById(),
                                created.uploadedAt());
        return new Accepted(stored, previous.isPresent(), alerts);
    }

    /**
     * One pass over the file. With {@code uploadId} the valid rows are stored in batches as they
     * come (pass 2); without it nothing is kept (pass 1). Memory stays flat either way.
     */
    private UploadReport validate(
            RowSource rows,
            Format format,
            List<TemplateColumn> columns,
            YearMonth month,
            Long uploadId,
            CheckDeadline deadline)
            throws UnreadableFileException {
        UploadValidator validator = new UploadValidator(columns, month, format);
        List<ParsedRow> batch = new ArrayList<>(uploadId == null ? 0 : BATCH);
        RowSink sink =
                new RowSink() {
                    @Override
                    public boolean accept(int rowNo, List<RawCell> cells) {
                        deadline.check();
                        Optional<ParsedRow> row = validator.accept(rowNo, cells);
                        if (uploadId != null && row.isPresent()) {
                            batch.add(row.get());
                            if (batch.size() == BATCH) {
                                uploads.insertRows(uploadId, batch);
                                batch.clear();
                            }
                        }
                        return !validator.stopped();
                    }

                    /** Every few KB of input, in every part: the budget covers all the work. */
                    @Override
                    public void checkpoint() {
                        deadline.check();
                    }
                };
        rows.read(sink);
        if (uploadId != null) {
            uploads.insertRows(uploadId, batch);
        }
        return validator.finish();
    }

    private static ApiException rejected(
            UploadReport report, long siteId, long templateId, YearMonth month) {
        log.info(
                "Upload rejected: {} problems (site {}, template {}, month {})",
                report.totalErrors(),
                siteId,
                templateId,
                month); // counts only, never cell values
        List<FieldProblem> errors = new ArrayList<>(report.errors().size());
        for (UploadProblem p : report.errors()) {
            errors.add(new FieldProblem(p.row(), p.column(), p.code(), p.message(), p.value()));
        }
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("totalErrors", report.totalErrors());
        extra.put("truncated", report.truncated());
        return new ApiException(
                ErrorCode.UPLOAD_VALIDATION_FAILED,
                "Nothing was saved. Fix these errors and upload again.",
                errors,
                extra);
    }

    private static ApiException unreadable(UnreadableFileException e) {
        ErrorCode code =
                e.reason() == UnreadableFileException.Reason.TOO_MUCH_DATA
                        ? ErrorCode.FILE_TOO_LARGE
                        : ErrorCode.UNSUPPORTED_FILE_TYPE;
        return new ApiException(
                code, e.getMessage(), List.of(), Map.of("reason", e.reason().name()));
    }

    private static Long id(String field, String raw, List<FieldProblem> problems) {
        if (raw == null || raw.isBlank()) {
            problems.add(new FieldProblem(field, "REQUIRED", "This field is required."));
            return null;
        }
        try {
            long id = Long.parseLong(raw.strip());
            if (id > 0) {
                return id;
            }
        } catch (NumberFormatException e) {
            // reported below
        }
        problems.add(new FieldProblem(field, "INVALID", "Must be a positive whole number."));
        return null;
    }

    /** BR-07 / D-6: past and current months in the company's time zone; future months refused. */
    private YearMonth month(String raw, List<FieldProblem> problems) {
        if (raw == null || raw.isBlank()) {
            problems.add(new FieldProblem("month", "REQUIRED", "This field is required."));
            return null;
        }
        if (!MONTH.matcher(raw.strip()).matches()) {
            problems.add(new FieldProblem("month", "INVALID", "Use the format 2026-10."));
            return null;
        }
        YearMonth month;
        try {
            month = YearMonth.parse(raw.strip());
        } catch (DateTimeParseException e) {
            problems.add(new FieldProblem("month", "INVALID", "Use the format 2026-10."));
            return null;
        }
        YearMonth current = YearMonth.now(clock.withZone(company.zone()));
        if (month.isAfter(current)) {
            problems.add(
                    new FieldProblem("month", "FUTURE_MONTH", "A future month can't be uploaded."));
            return null;
        }
        return month;
    }
}
