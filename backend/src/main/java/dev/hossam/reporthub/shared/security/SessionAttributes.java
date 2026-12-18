package dev.hossam.reporthub.shared.security;

/** Names of the attributes ReportHub keeps in the HTTP session. */
public final class SessionAttributes {

    /**
     * When the user signed in ({@link java.time.Instant}); the 8-hour limit counts from it (D-4).
     */
    public static final String SIGNED_IN_AT = "reporthub.signedInAt";

    private SessionAttributes() {}
}
