package dev.hossam.reporthub.shared.security;

/**
 * Who may call an endpoint, as ready-made {@code @PreAuthorize} expressions (decision P-8), e.g.
 * {@code @PreAuthorize(Roles.ADMIN_ONLY)}. Role names match {@code app_user.role}.
 */
public final class Roles {

    public static final String ADMIN = "ADMIN";
    public static final String UPLOADER = "UPLOADER";
    public static final String VIEWER = "VIEWER";

    /** Any signed-in user, whatever the role. */
    public static final String ANY_SIGNED_IN = "isAuthenticated()";

    public static final String ADMIN_ONLY = "hasRole('ADMIN')";

    /** Uploads (US-06): uploaders for their sites, admins for all (BR-05). */
    public static final String UPLOADER_OR_ADMIN = "hasAnyRole('UPLOADER', 'ADMIN')";

    private Roles() {}
}
