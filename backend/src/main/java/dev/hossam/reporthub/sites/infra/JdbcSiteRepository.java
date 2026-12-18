package dev.hossam.reporthub.sites.infra;

import dev.hossam.reporthub.sites.domain.Site;
import dev.hossam.reporthub.sites.domain.SiteRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Plain SQL with bound parameters only (threat model: SQL injection). */
@Repository
class JdbcSiteRepository implements SiteRepository {

    private static final String COLUMNS =
            "select id, code, name_en, name_ar, city, active from site";

    private final JdbcClient jdbc;

    JdbcSiteRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Site> findAll(Boolean active) {
        if (active == null) {
            return jdbc.sql(COLUMNS + " order by code").query(JdbcSiteRepository::map).list();
        }
        return jdbc.sql(COLUMNS + " where active = :active order by code")
                .param("active", active)
                .query(JdbcSiteRepository::map)
                .list();
    }

    @Override
    public List<Site> findByIds(Collection<Long> ids, Boolean active) {
        if (ids.isEmpty()) {
            return List.of(); // "in ()" isn't valid SQL
        }
        String filter = active == null ? "" : " and active = :active";
        var statement =
                jdbc.sql(COLUMNS + " where id in (:ids)" + filter + " order by code")
                        .param("ids", List.copyOf(ids));
        if (active != null) {
            statement = statement.param("active", active);
        }
        return statement.query(JdbcSiteRepository::map).list();
    }

    @Override
    public Set<Long> activeIdsAmong(Collection<Long> ids) {
        if (ids.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(
                jdbc.sql("select id from site where active and id in (:ids)")
                        .param("ids", List.copyOf(ids))
                        .query(Long.class)
                        .list());
    }

    private static Site map(ResultSet rs, int row) throws SQLException {
        return new Site(
                rs.getLong("id"),
                rs.getString("code"),
                rs.getString("name_en"),
                rs.getString("name_ar"),
                rs.getString("city"),
                rs.getBoolean("active"));
    }
}
