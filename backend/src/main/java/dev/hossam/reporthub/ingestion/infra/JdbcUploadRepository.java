package dev.hossam.reporthub.ingestion.infra;

import dev.hossam.reporthub.ingestion.domain.ParsedRow;
import dev.hossam.reporthub.ingestion.domain.Upload;
import dev.hossam.reporthub.ingestion.domain.UploadRepository;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Uploads and their rows (V6). Rows go in JDBC batches (with {@code reWriteBatchedInserts=true} the
 * driver sends one multi-row insert per batch), so 50,000 rows take a few hundred round trips, not
 * 50,000.
 */
@Repository
class JdbcUploadRepository implements UploadRepository {

    private static final String COLUMNS =
            "id, site_id, template_id, period_month, version, status, file_name, file_size, row_count,"
                    + " uploaded_by, uploaded_at";

    /**
     * Numbers as plain decimals ({@code 0.0000001}, never {@code 1E-7}), keys in template order.
     */
    private static final JsonMapper JSON =
            JsonMapper.builder().enable(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN).build();

    private final JdbcClient jdbc;
    private final JdbcTemplate batch;

    JdbcUploadRepository(JdbcClient jdbc, JdbcTemplate batch) {
        this.jdbc = jdbc;
        this.batch = batch;
    }

    @Override
    public Optional<Upload> findActive(long siteId, long templateId, YearMonth month) {
        return jdbc.sql(
                        "select "
                                + COLUMNS
                                + " from upload where site_id = ? and template_id = ?"
                                + " and period_month = ? and status = 'ACTIVE'")
                .params(siteId, templateId, date(month))
                .query(JdbcUploadRepository::upload)
                .optional();
    }

    @Override
    public int nextVersion(long siteId, long templateId, YearMonth month) {
        return jdbc.sql(
                        "select coalesce(max(version), 0) + 1 from upload"
                                + " where site_id = ? and template_id = ? and period_month = ?")
                .params(siteId, templateId, date(month))
                .query(Integer.class)
                .single();
    }

    @Override
    public void supersede(long uploadId) {
        jdbc.sql("update upload set status = 'SUPERSEDED' where id = ? and status = 'ACTIVE'")
                .param(uploadId)
                .update();
    }

    @Override
    public Upload insert(NewUpload u) {
        return jdbc.sql(
                        "insert into upload (site_id, template_id, period_month, version, status, file_name,"
                                + " file_size, row_count, uploaded_by) values (?, ?, ?, ?, 'ACTIVE', ?, ?, ?, ?)"
                                + " returning "
                                + COLUMNS)
                .params(
                        u.siteId(),
                        u.templateId(),
                        date(u.month()),
                        u.version(),
                        u.fileName(),
                        u.fileSize(),
                        u.rowCount(),
                        u.uploadedById())
                .query(JdbcUploadRepository::upload)
                .single();
    }

    @Override
    public void insertRows(long uploadId, List<ParsedRow> rows) {
        if (rows.isEmpty()) {
            return;
        }
        batch.batchUpdate(
                "insert into data_row (upload_id, row_no, row_values) values (?, ?, ?::jsonb)",
                rows,
                rows.size(),
                (ps, row) -> {
                    ps.setLong(1, uploadId);
                    ps.setInt(2, row.rowNo());
                    ps.setString(3, json(row.values()));
                });
    }

    @Override
    public void updateRowCount(long uploadId, int rowCount) {
        jdbc.sql("update upload set row_count = ? where id = ?")
                .params(rowCount, uploadId)
                .update();
    }

    /** ADR-004: numbers as JSON numbers, dates as "yyyy-MM-dd", texts as strings. */
    static String json(Map<String, Object> values) {
        Map<String, Object> out = new LinkedHashMap<>();
        values.forEach((key, value) ->
                out.put(
                        key,
                        switch (value) {
                            case BigDecimal number -> number;
                            case LocalDate date -> date.toString();
                            case String text -> text;
                            default ->
                                    throw new IllegalArgumentException(
                                            "Unexpected " + value.getClass());
                        }));
        return JSON.writeValueAsString(out);
    }

    static Upload upload(ResultSet rs, int rowNum) throws SQLException {
        return new Upload(
                rs.getLong("id"),
                rs.getLong("site_id"),
                rs.getLong("template_id"),
                YearMonth.from(rs.getDate("period_month").toLocalDate()),
                rs.getInt("version"),
                Upload.Status.valueOf(rs.getString("status")),
                rs.getString("file_name"),
                rs.getLong("file_size"),
                rs.getInt("row_count"),
                rs.getLong("uploaded_by"),
                rs.getTimestamp("uploaded_at").toInstant());
    }

    static Date date(YearMonth month) {
        return Date.valueOf(month.atDay(1));
    }
}
