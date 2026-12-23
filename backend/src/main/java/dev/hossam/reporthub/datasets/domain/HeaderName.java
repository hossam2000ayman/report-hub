package dev.hossam.reporthub.datasets.domain;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.modulith.NamedInterface;

/**
 * BR-03: file headers match template headers "case- and space-insensitive", in either language. One
 * normaliser for the template editor (uniqueness) and the upload (matching, F4), so the two can
 * never disagree (spec F3 D-7).
 */
@NamedInterface("model")
public final class HeaderName {

    /**
     * Any run of whitespace, including tabs and non-breaking spaces that Excel cells often hold.
     */
    private static final Pattern SPACES = Pattern.compile("[\\s\\u00A0\\u2007\\u202F]+");

    private HeaderName() {}

    /**
     * Unicode NFC (the same letter typed two ways becomes one form), spaces collapsed and trimmed,
     * lower-cased with {@link Locale#ROOT} so the result never depends on the server's language.
     */
    public static String normalize(String header) {
        if (header == null) {
            return "";
        }
        String composed = Normalizer.normalize(header, Normalizer.Form.NFC);
        return SPACES.matcher(composed).replaceAll(" ").strip().toLowerCase(Locale.ROOT);
    }
}
