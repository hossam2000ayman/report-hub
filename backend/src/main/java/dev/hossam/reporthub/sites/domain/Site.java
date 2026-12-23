package dev.hossam.reporthub.sites.domain;

import org.springframework.modulith.NamedInterface;

/**
 * A warehouse or branch that uploads monthly files (US-03). Deactivated sites keep their history
 * but can't receive uploads (BR-08). Other modules may read it (names in the PDF, F6).
 */
@NamedInterface("model")
public record Site(
        long id, String code, String nameEn, String nameAr, String city, boolean active) {}
