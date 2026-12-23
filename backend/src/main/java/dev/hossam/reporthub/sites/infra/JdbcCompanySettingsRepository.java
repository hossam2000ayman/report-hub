package dev.hossam.reporthub.sites.infra;

import dev.hossam.reporthub.sites.domain.CompanySettings;
import dev.hossam.reporthub.sites.domain.CompanySettingsRepository;
import dev.hossam.reporthub.sites.domain.LogoImage;
import java.time.ZoneId;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Reads and writes the single {@code company_settings} row (id = 1, created by V1). */
@Repository
class JdbcCompanySettingsRepository implements CompanySettingsRepository {

    private final JdbcClient jdbc;

    JdbcCompanySettingsRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public CompanySettings get() {
        // The logo bytes are not loaded here; only whether there is one.
        return jdbc.sql(
                        "select name_en, name_ar, timezone, logo is not null as has_logo"
                                + " from company_settings where id = 1")
                .query((rs, row) ->
                        new CompanySettings(
                                rs.getString("name_en"),
                                rs.getString("name_ar"),
                                ZoneId.of(rs.getString("timezone")),
                                rs.getBoolean("has_logo")))
                .single();
    }

    @Override
    public void updateNamesAndZone(String nameEn, String nameAr, ZoneId timezone) {
        jdbc.sql(
                        "update company_settings set name_en = :nameEn, name_ar = :nameAr,"
                                + " timezone = :timezone where id = 1")
                .param("nameEn", nameEn)
                .param("nameAr", nameAr)
                .param("timezone", timezone.getId())
                .update();
    }

    @Override
    public Optional<StoredLogo> logo() {
        return jdbc.sql(
                        "select logo, logo_content_type from company_settings"
                                + " where id = 1 and logo is not null")
                .query((rs, row) ->
                        new StoredLogo(rs.getBytes("logo"), rs.getString("logo_content_type")))
                .optional();
    }

    @Override
    public void saveLogo(LogoImage logo) {
        jdbc.sql(
                        "update company_settings set logo = :bytes, logo_content_type = :type"
                                + " where id = 1")
                .param("bytes", logo.bytes())
                .param("type", logo.contentType())
                .update();
    }
}
