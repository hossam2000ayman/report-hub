package dev.hossam.reporthub.datasets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.hossam.reporthub.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/** V5: the database keeps the last guard on template rules (spec F3 §6). */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class V5MigrationTests {

    @Autowired JdbcClient jdbc;

    private long template;
    private long column;

    @BeforeEach
    void aTemplateWithOneNumberColumn() {
        template =
                jdbc.sql(
                                "insert into dataset_template (name_en, name_ar)"
                                        + " values ('V5 test', 'اختبار') returning id")
                        .query(Long.class)
                        .single();
        column = insertColumn("temp", "NUMBER", 0);
    }

    private long insertColumn(String key, String type, int position) {
        return jdbc.sql(
                        "insert into template_column (template_id, position, column_key, header_en,"
                                + " header_ar, type, required) values (?, ?, ?, ?, ?, ?, true)"
                                + " returning id")
                .params(template, position, key, key, key, type)
                .query(Long.class)
                .single();
    }

    @Test
    void US04_pctOutsideWithoutRowLimitRejected() {
        assertThatThrownBy(() ->
                        jdbc.sql(
                                        "insert into kpi_definition (template_id, column_id, code,"
                                                + " name_en, name_ar, aggregation) values (?, ?, 'pct',"
                                                + " 'P', 'ن', 'PCT_OUTSIDE')")
                                .params(template, column)
                                .update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void D8_templateNamesUniqueAnyCase() {
        assertThatThrownBy(() ->
                        jdbc.sql(
                                        "insert into dataset_template (name_en, name_ar)"
                                                + " values ('V5 TEST', 'آخر')")
                                .update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void US04_minMaxOnlyOnNumberColumns() {
        long text = insertColumn("note", "TEXT", 1);

        assertThatThrownBy(() ->
                        jdbc.sql("update template_column set min_value = 1 where id = ?")
                                .param(text)
                                .update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    /** One failing statement per test: PostgreSQL aborts the whole transaction after an error. */
    @Test
    void US04_minNotAboveMax() {
        assertThatThrownBy(() ->
                        jdbc.sql(
                                        "update template_column set min_value = 10, max_value = 1"
                                                + " where id = ?")
                                .param(column)
                                .update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    /** Keys are unique per template, checked at commit, so one save can swap two keys. */
    @Test
    void US04_keysCanBeSwappedInOneTransaction() {
        long other = insertColumn("humidity", "NUMBER", 1);

        jdbc.sql("update template_column set column_key = 'humidity' where id = ?")
                .param(column)
                .update();
        jdbc.sql("update template_column set column_key = 'temp' where id = ?")
                .param(other)
                .update();
        jdbc.sql("set constraints all immediate").update(); // what commit would check

        assertThat(
                        jdbc.sql("select count(*) from template_column where template_id = ?")
                                .param(template)
                                .query(Integer.class)
                                .single())
                .isEqualTo(2);
    }

    @Test
    void US04_columnUsedByAKpiCannotBeDeleted() {
        jdbc.sql(
                        "insert into kpi_definition (template_id, column_id, code, name_en, name_ar,"
                                + " aggregation) values (?, ?, 'avg', 'A', 'م', 'AVG')")
                .params(template, column)
                .update();

        assertThatThrownBy(() ->
                        jdbc.sql("delete from template_column where id = ?").param(column).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
