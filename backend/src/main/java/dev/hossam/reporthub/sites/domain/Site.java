package dev.hossam.reporthub.sites.domain;

/**
 * A warehouse or branch that uploads monthly files (US-03). Deactivated sites keep their history
 * but can't receive uploads (BR-08). Create/update rules arrive with F2.1.
 */
public record Site(
        long id, String code, String nameEn, String nameAr, String city, boolean active) {}
