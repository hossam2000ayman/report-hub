/**
 * The analytics module's public API (ADR-001): {@code KpiService} for the upload use case, and the
 * {@code UploadRows} port that {@code ingestion} implements, so analytics reads stored rows without
 * depending on ingestion (spec F4 D-3: no module cycle).
 */
@NamedInterface("application")
package dev.hossam.reporthub.analytics.application;

import org.springframework.modulith.NamedInterface;
