package dev.hossam.reporthub.shared.error;

import java.net.URI;
import java.util.Locale;
import org.springframework.http.HttpStatus;

/**
 * The stable error codes of docs/api-conventions.md. The SPA translates the {@code code}, so a code
 * never changes meaning once released; add new ones instead.
 */
public enum ErrorCode {
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "Request is invalid"),
    NOT_AUTHENTICATED(HttpStatus.UNAUTHORIZED, "Not authenticated"),
    BAD_CREDENTIALS(HttpStatus.UNAUTHORIZED, "Email or password is incorrect"),
    ACCESS_DENIED(HttpStatus.FORBIDDEN, "Access denied"),
    SITE_NOT_ASSIGNED(HttpStatus.FORBIDDEN, "Site not assigned to you"),
    CSRF_INVALID(HttpStatus.FORBIDDEN, "Missing or invalid CSRF token"),
    PASSWORD_CHANGE_REQUIRED(HttpStatus.FORBIDDEN, "Password change required"),
    /** Not allowed on the public demo (NFR-06): passwords, user edits, new admins. */
    DEMO_RESTRICTED(HttpStatus.FORBIDDEN, "Not available in the demo"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "Not found"),
    DUPLICATE(HttpStatus.CONFLICT, "Already exists"),
    TEMPLATE_LOCKED(HttpStatus.CONFLICT, "Template columns are locked"),
    SITE_INACTIVE(HttpStatus.CONFLICT, "Site is inactive"),
    TEMPLATE_NOT_ASSIGNED(HttpStatus.CONFLICT, "Template not assigned to this site"),
    SELF_CHANGE_NOT_ALLOWED(HttpStatus.CONFLICT, "You can't change your own role or status"),
    FILE_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "File is too large"),
    /** A non-upload request body over 1 MB (security review H1, threat model DoS). */
    REQUEST_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "Request body is too large"),
    UNSUPPORTED_FILE_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported file type"),
    UPLOAD_VALIDATION_FAILED(HttpStatus.UNPROCESSABLE_CONTENT, "Upload validation failed"),
    TOO_MANY_ATTEMPTS(HttpStatus.TOO_MANY_REQUESTS, "Too many attempts"),
    /** One report per user and two in the app at a time (spec F6 D-2); Retry-After in seconds. */
    REPORT_IN_PROGRESS(HttpStatus.TOO_MANY_REQUESTS, "Report in progress"),
    /** Too many big files are being checked at once; try again in a moment (memory budget). */
    SERVER_BUSY(HttpStatus.SERVICE_UNAVAILABLE, "Server busy"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Internal error");

    private final HttpStatus status;
    private final String title;

    ErrorCode(HttpStatus status, String title) {
        this.status = status;
        this.title = title;
    }

    public HttpStatus status() {
        return status;
    }

    public String title() {
        return title;
    }

    /** e.g. {@code https://reporthub.dev/problems/not-authenticated} */
    public URI type() {
        return URI.create(
                "https://reporthub.dev/problems/"
                        + name().toLowerCase(Locale.ROOT).replace('_', '-'));
    }
}
