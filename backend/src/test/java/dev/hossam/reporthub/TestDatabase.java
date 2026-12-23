package dev.hossam.reporthub;

import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Test clean-up in foreign-key order. Production never deletes users (BR-14), so the schema has no
 * cascades; tests delete children first.
 */
public final class TestDatabase {

    private TestDatabase() {}

    /** Sessions, audit entries, site assignments and users (sites stay). */
    public static void deleteUsers(JdbcClient jdbc) {
        jdbc.sql("delete from spring_session").update();
        jdbc.sql("delete from audit_log").update();
        jdbc.sql("delete from user_site").update();
        jdbc.sql("delete from app_user").update();
    }

    /** {@link #deleteUsers} plus all sites. */
    public static void deleteUsersAndSites(JdbcClient jdbc) {
        deleteUsers(jdbc);
        jdbc.sql("delete from site").update();
    }
}
