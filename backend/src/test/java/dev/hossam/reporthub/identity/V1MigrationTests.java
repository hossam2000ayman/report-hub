package dev.hossam.reporthub.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.hossam.reporthub.TestcontainersConfiguration;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/** V1 on a real PostgreSQL 17: the rules that live in the database (docs/data-model.md). */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional // each test rolls back
class V1MigrationTests {

    @Autowired Flyway flyway;
    @Autowired JdbcClient jdbc;

    @Test
    void V1_appliesCleanly() {
        // V1 applied successfully, whatever later versions exist
        assertThat(flyway.info().applied())
                .anySatisfy(m -> {
                    assertThat(m.getVersion().getVersion()).isEqualTo("1");
                    assertThat(m.getState().isApplied()).isTrue();
                    assertThat(m.getState().isFailed()).isFalse();
                });
    }

    @Test
    void V1_upperCaseEmailRejectedByDatabase() {
        assertThatThrownBy(() -> insertUser("Sara@acme.test", "UPLOADER"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void V1_unknownRoleRejectedByDatabase() {
        assertThatThrownBy(() -> insertUser("sara@acme.test", "OWNER"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void V1_companySettingsHasExactlyOneRow() {
        assertThat(jdbc.sql("select count(*) from company_settings").query(Long.class).single())
                .isEqualTo(1);
        assertThatThrownBy(() -> jdbc.sql("insert into company_settings (id) values (2)").update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private void insertUser(String email, String role) {
        jdbc.sql(
                        "insert into app_user (email, password_hash, display_name, role)"
                                + " values (?, 'hash', 'Sara', ?)")
                .params(email, role)
                .update();
    }
}
