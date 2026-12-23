package dev.hossam.reporthub;

import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Test clean-up in foreign-key order. Production never deletes users (BR-14), so the schema has no
 * cascades; tests delete children first.
 */
public final class TestDatabase {

    private TestDatabase() {}

    /** Uploads with their rows and KPI values. */
    public static void deleteUploads(JdbcClient jdbc) {
        jdbc.sql("delete from kpi_value").update();
        jdbc.sql("delete from data_row").update();
        jdbc.sql("delete from upload").update();
    }

    /** Sessions, audit entries, uploads, site assignments and users (sites stay). */
    public static void deleteUsers(JdbcClient jdbc) {
        deleteUploads(jdbc); // uploads point at their uploader
        jdbc.sql("delete from spring_session").update();
        jdbc.sql("delete from audit_log").update();
        jdbc.sql("delete from user_site").update();
        jdbc.sql("delete from app_user").update();
    }

    /** {@link #deleteUsers} plus all templates and sites (templates point at sites). */
    public static void deleteUsersAndSites(JdbcClient jdbc) {
        deleteUsers(jdbc);
        deleteTemplates(jdbc);
        jdbc.sql("delete from site").update();
    }

    /** Templates and everything that belongs to them. */
    public static void deleteTemplates(JdbcClient jdbc) {
        deleteUploads(jdbc);
        jdbc.sql("delete from kpi_threshold").update();
        jdbc.sql("delete from kpi_definition").update();
        jdbc.sql("delete from template_column").update();
        jdbc.sql("delete from template_site").update();
        jdbc.sql("delete from dataset_template").update();
    }
}
