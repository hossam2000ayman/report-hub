package dev.hossam.reporthub.ingestion.domain;

/**
 * The file name kept for history (spec F4 §2): what the browser sends is client data, so a path is
 * stripped ({@code C:\Users\sara\climate.xlsx} → {@code climate.xlsx}), control and bidi-override
 * characters are removed (they could make a name display differently from what it is), and it is
 * cut to 255 characters. It is shown escaped, never used as a path on the server.
 */
public final class UploadFileName {

    public static final int MAX = 255;

    private UploadFileName() {}

    public static String clean(String original) {
        String name = original == null ? "" : original;
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        name = name.substring(slash + 1);
        StringBuilder kept = new StringBuilder(name.length());
        name.codePoints()
                .filter(c -> !Character.isISOControl(c) && !isBidiControl(c))
                .forEach(kept::appendCodePoint);
        name = kept.toString().strip();
        if (name.codePointCount(0, name.length()) > MAX) {
            name = name.substring(0, name.offsetByCodePoints(0, MAX));
        }
        return name.isEmpty() ? "upload" : name;
    }

    private static boolean isBidiControl(int c) {
        return (c >= 0x202A && c <= 0x202E)
                || (c >= 0x2066 && c <= 0x2069)
                || c == 0x200E
                || c == 0x200F;
    }
}
