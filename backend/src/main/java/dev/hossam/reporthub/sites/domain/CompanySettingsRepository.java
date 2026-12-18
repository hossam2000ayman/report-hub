package dev.hossam.reporthub.sites.domain;

import java.time.ZoneId;
import java.util.Optional;

/** The single {@code company_settings} row (a "port"; {@code infra} implements it with JDBC). */
public interface CompanySettingsRepository {

    CompanySettings get();

    void updateNamesAndZone(String nameEn, String nameAr, ZoneId timezone);

    Optional<StoredLogo> logo();

    void saveLogo(LogoImage logo);

    /** The stored logo as served: bytes plus the content type checked at upload. */
    record StoredLogo(byte[] bytes, String contentType) {}
}
