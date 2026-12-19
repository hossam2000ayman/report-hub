package dev.hossam.reporthub.sites.domain;

import java.time.ZoneId;
import java.util.Set;

/**
 * BR-07: months are calendar months in the company's time zone. Only IANA <em>region</em> ids such
 * as {@code Africa/Cairo} are accepted (spec F2 D-7): a fixed offset like {@code +02:00} or {@code
 * Etc/GMT-2} ignores daylight saving, so it would put month boundaries at the wrong hour.
 */
public final class CompanyTimeZone {

    private static final Set<String> REGIONS = ZoneId.getAvailableZoneIds();

    private CompanyTimeZone() {}

    /**
     * @throws IllegalArgumentException for offsets, Etc/ zones, aliases like UTC, or unknown ids
     */
    public static ZoneId parse(String raw) {
        String id = raw == null ? "" : raw.strip();
        boolean region =
                id.contains("/")
                        && !id.startsWith("Etc/")
                        && !id.startsWith("SystemV/")
                        && REGIONS.contains(id);
        if (!region) {
            throw new IllegalArgumentException("not an IANA region time zone");
        }
        return ZoneId.of(id);
    }
}
