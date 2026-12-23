package dev.hossam.reporthub.reporting.infra;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ADR-005 spike rule 2: the PDF renderer clips an SVG whose root has decimal {@code width} / {@code
 * height}, and only scales it with a {@code viewBox}. Also drops the XML prolog and DOCTYPE,
 * because the SVG is embedded inline in the report's XHTML.
 */
final class SvgSizeFixer {

    private static final Pattern ROOT = Pattern.compile("<svg\\b[^>]*>");
    private static final Pattern SIZE = Pattern.compile("\\b(width|height)=([\"'])([0-9.]+)\\2");

    private SvgSizeFixer() {}

    static String fix(String svg) {
        int start = svg.indexOf("<svg");
        if (start < 0) {
            throw new IllegalArgumentException("Not an SVG document");
        }
        String body = svg.substring(start);
        Matcher root = ROOT.matcher(body);
        if (!root.lookingAt()) {
            throw new IllegalArgumentException("Not an SVG root element");
        }
        String tag = root.group();
        long[] size = {0, 0};
        StringBuilder fixed = new StringBuilder();
        Matcher m = SIZE.matcher(tag);
        while (m.find()) {
            long v = new BigDecimal(m.group(3)).setScale(0, RoundingMode.HALF_UP).longValueExact();
            size[m.group(1).equals("width") ? 0 : 1] = v;
            m.appendReplacement(fixed, m.group(1) + "=\"" + v + "\"");
        }
        m.appendTail(fixed);
        String newTag = fixed.toString();
        if (!newTag.contains("viewBox") && size[0] > 0 && size[1] > 0) {
            newTag =
                    newTag.substring(0, newTag.length() - 1)
                            + " viewBox=\"0 0 "
                            + size[0]
                            + " "
                            + size[1]
                            + "\">";
        }
        return newTag + body.substring(tag.length());
    }
}
