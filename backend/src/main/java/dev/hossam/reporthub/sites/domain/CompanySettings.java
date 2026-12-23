package dev.hossam.reporthub.sites.domain;

import java.time.ZoneId;

/** The one company of this deployment (US-17): names for the UI and PDF, time zone (BR-07). */
public record CompanySettings(String nameEn, String nameAr, ZoneId timezone, boolean hasLogo) {}
