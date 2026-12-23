package dev.hossam.reporthub.shared.security;

import java.util.Set;
import org.springframework.http.HttpMethod;

/**
 * Endpoints only an ADMIN may call, also enforced at the URL level (before the request body is
 * read). Why both: Spring reads and validates {@code @RequestBody} before {@code @PreAuthorize}
 * runs, so with method security alone a VIEWER sending bad JSON to an admin endpoint got 400
 * (revealing validation rules) instead of 403. {@code RoleRulesTests} fails the build if this list
 * and the {@code @PreAuthorize(Roles.ADMIN_ONLY)} annotations ever disagree.
 */
public final class AdminEndpoints {

    /** {@code "METHOD /path/pattern"}, exactly as written on the controller mappings. */
    public static final Set<String> ALL =
            Set.of(
                    "GET /api/users",
                    "POST /api/users",
                    "PUT /api/users/{userId}",
                    "POST /api/users/{userId}/reset-password",
                    "POST /api/sites",
                    "PUT /api/sites/{siteId}",
                    "PUT /api/company",
                    "PUT /api/company/logo",
                    "POST /api/templates",
                    "PUT /api/templates/{templateId}",
                    "PUT /api/thresholds/{kpiId}",
                    "DELETE /api/thresholds/{kpiId}",
                    "GET /api/diagnostics/client-address");

    private AdminEndpoints() {}

    static HttpMethod method(String endpoint) {
        return HttpMethod.valueOf(endpoint.substring(0, endpoint.indexOf(' ')));
    }

    static String pattern(String endpoint) {
        return endpoint.substring(endpoint.indexOf(' ') + 1);
    }
}
