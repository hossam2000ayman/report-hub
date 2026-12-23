package dev.hossam.reporthub.sites.domain;

/** The uploaded file can't be the company logo (spec F2 D-4). */
public class InvalidLogoException extends RuntimeException {

    public enum Reason {
        /** Over 1 MiB (413 FILE_TOO_LARGE). */
        FILE_TOO_LARGE,
        /** Not a readable PNG or JPEG, whatever its name says (415 UNSUPPORTED_FILE_TYPE). */
        UNSUPPORTED_TYPE,
        /** Wider or taller than 2000 pixels (400, field code IMAGE_TOO_LARGE). */
        IMAGE_TOO_LARGE
    }

    private final Reason reason;

    public InvalidLogoException(Reason reason) {
        super("invalid logo: " + reason);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
