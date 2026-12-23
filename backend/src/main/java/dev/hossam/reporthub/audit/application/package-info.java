/**
 * The audit module's public API: other modules call {@link
 * dev.hossam.reporthub.audit.application.AuditService} (ADR-001: modules talk through application
 * services).
 */
@NamedInterface("application")
package dev.hossam.reporthub.audit.application;

import org.springframework.modulith.NamedInterface;
