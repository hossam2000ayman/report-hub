package dev.hossam.reporthub.ingestion.infra;

import dev.hossam.reporthub.analytics.application.UploadRef;
import dev.hossam.reporthub.analytics.application.UploadRows;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Analytics' view of the stored rows (spec F4 D-3). Rows are streamed with a fetch size, so
 * PostgreSQL sends them in pages instead of all 50,000 at once (inside a transaction, which every
 * caller has).
 */
@Repository
class JdbcUploadRows implements UploadRows {

    private static final int FETCH_SIZE = 1_000;

    private final JdbcTemplate jdbc;

    JdbcUploadRows(DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.jdbc.setFetchSize(FETCH_SIZE);
    }

    @Override
    public List<UploadRef> activeUploads(long templateId) {
        return jdbc.query(
                "select id, template_id, site_id, period_month from upload"
                        + " where template_id = ? and status = 'ACTIVE' order by period_month, site_id",
                (rs, n) ->
                        new UploadRef(
                                rs.getLong("id"),
                                rs.getLong("template_id"),
                                rs.getLong("site_id"),
                                YearMonth.from(rs.getDate("period_month").toLocalDate())),
                templateId);
    }

    @Override
    public void forEachRow(long uploadId, List<String> columnKeys, Consumer<List<String>> row) {
        if (columnKeys.isEmpty()) {
            return;
        }
        // one "row_values ->> ?" per key: keys are bound as parameters, never written into the SQL
        String select =
                String.join(", ", columnKeys.stream().map(k -> "row_values ->> ?").toList());
        List<Object> params = new ArrayList<>(columnKeys);
        params.add(uploadId);
        String[] values = new String[columnKeys.size()];
        List<String> view = Arrays.asList(values);
        jdbc.query(
                "select " + select + " from data_row where upload_id = ? order by row_no",
                rs -> {
                    for (int i = 0; i < values.length; i++) {
                        values[i] = rs.getString(i + 1);
                    }
                    row.accept(view);
                },
                params.toArray());
    }
}
