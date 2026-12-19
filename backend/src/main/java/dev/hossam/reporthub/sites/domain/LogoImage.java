package dev.hossam.reporthub.sites.domain;

import dev.hossam.reporthub.sites.domain.InvalidLogoException.Reason;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Iterator;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

/**
 * A checked company logo (US-17, spec F2 D-4, threat model: stored XSS via a fake image).
 *
 * <ul>
 *   <li>At most 1 MiB.
 *   <li>The type comes from the first bytes ("magic bytes"), never from the file name or the
 *       client's Content-Type, so an HTML or SVG file named logo.png is refused.
 *   <li>Width and height (at most 2000) are read from the image header without decoding the pixels:
 *       a small file can claim 20,000 × 20,000 pixels and fill the memory if decoded (a
 *       "decompression bomb").
 * </ul>
 *
 * @param contentType {@code image/png} or {@code image/jpeg}, as stored and served
 */
public record LogoImage(byte[] bytes, String contentType, int width, int height) {

    public static final int MAX_BYTES = 1024 * 1024;
    public static final int MAX_SIDE = 2000;

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};

    public LogoImage {
        bytes = bytes.clone(); // a record must not share a mutable array with the caller
    }

    @Override
    public byte[] bytes() {
        return bytes.clone();
    }

    public static LogoImage of(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            throw new InvalidLogoException(Reason.UNSUPPORTED_TYPE);
        }
        if (bytes.length > MAX_BYTES) {
            throw new InvalidLogoException(Reason.FILE_TOO_LARGE);
        }
        String format;
        String contentType;
        if (startsWith(bytes, PNG)) {
            format = "png";
            contentType = "image/png";
        } else if (startsWith(bytes, JPEG)) {
            format = "jpeg";
            contentType = "image/jpeg";
        } else {
            throw new InvalidLogoException(Reason.UNSUPPORTED_TYPE);
        }
        int[] size = headerSize(bytes, format);
        if (size[0] > MAX_SIDE || size[1] > MAX_SIDE) {
            throw new InvalidLogoException(Reason.IMAGE_TOO_LARGE);
        }
        return new LogoImage(bytes, contentType, size[0], size[1]);
    }

    /**
     * Width and height from the header only (ImageReader.getWidth/getHeight, no pixel decoding).
     */
    private static int[] headerSize(byte[] bytes, String format) {
        Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(format);
        if (!readers.hasNext()) {
            throw new InvalidLogoException(Reason.UNSUPPORTED_TYPE);
        }
        ImageReader reader = readers.next();
        try (ImageInputStream in =
                ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            reader.setInput(in, true, true); // forward only, ignore metadata
            int width = reader.getWidth(0);
            int height = reader.getHeight(0);
            if (width <= 0 || height <= 0) {
                throw new InvalidLogoException(Reason.UNSUPPORTED_TYPE);
            }
            return new int[] {width, height};
        } catch (IOException | RuntimeException e) {
            if (e instanceof InvalidLogoException invalid) {
                throw invalid;
            }
            throw new InvalidLogoException(Reason.UNSUPPORTED_TYPE); // corrupt or truncated
        } finally {
            reader.dispose();
        }
    }

    private static boolean startsWith(byte[] bytes, byte[] prefix) {
        return bytes.length >= prefix.length
                && Arrays.equals(Arrays.copyOf(bytes, prefix.length), prefix);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof LogoImage logo
                && Arrays.equals(bytes, logo.bytes)
                && contentType.equals(logo.contentType);
    }

    @Override
    public int hashCode() {
        return 31 * Arrays.hashCode(bytes) + contentType.hashCode();
    }

    @Override
    public String toString() { // never print the image bytes
        return "LogoImage["
                + contentType
                + ", "
                + bytes.length
                + " bytes, "
                + width
                + "x"
                + height
                + "]";
    }
}
