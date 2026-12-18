package dev.hossam.reporthub.sites.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.hossam.reporthub.TestImages;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Spec F2 D-4 (logo) and D-7 (time zone): pure rules, no Spring. */
class CompanyRulesTest {

    @ParameterizedTest
    @ValueSource(
            strings = {
                "Africa/Cairo",
                "Asia/Riyadh",
                "Europe/London",
                "America/Argentina/Buenos_Aires"
            })
    void US17_regionTimeZonesAccepted(String zone) {
        assertThat(CompanyTimeZone.parse(zone).getId()).isEqualTo(zone);
    }

    /** Offsets ignore daylight saving; only real regions describe how a company's clocks move. */
    @ParameterizedTest
    @ValueSource(strings = {"+02:00", "UTC", "UTC+2", "GMT", "Etc/GMT-2", "Mars/Olympus", "", "  "})
    void US17_offsetsAndUnknownZonesRejected(String zone) {
        assertThatThrownBy(() -> CompanyTimeZone.parse(zone))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void US17_pngAndJpegTypesComeFromTheirBytes() {
        assertThat(LogoImage.of(TestImages.png(40, 20)).contentType()).isEqualTo("image/png");
        assertThat(LogoImage.of(TestImages.jpeg(40, 20)).contentType()).isEqualTo("image/jpeg");
    }

    /** A file named logo.png that is really SVG/HTML must never be served as an image. */
    @Test
    void US17_fakeImageIsUnsupported() {
        byte[] svg = "<svg onload=alert(1)></svg>".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> LogoImage.of(svg))
                .isInstanceOfSatisfying(
                        InvalidLogoException.class,
                        e ->
                                assertThat(e.reason())
                                        .isEqualTo(InvalidLogoException.Reason.UNSUPPORTED_TYPE));
    }

    @Test
    void US17_corruptPngIsUnsupported() {
        byte[] truncated = Arrays.copyOf(TestImages.png(40, 20), 12);

        assertThatThrownBy(() -> LogoImage.of(truncated))
                .isInstanceOfSatisfying(
                        InvalidLogoException.class,
                        e ->
                                assertThat(e.reason())
                                        .isEqualTo(InvalidLogoException.Reason.UNSUPPORTED_TYPE));
    }

    @Test
    void US17_over1MiBIsTooLarge() {
        byte[] big = Arrays.copyOf(TestImages.png(10, 10), LogoImage.MAX_BYTES + 1);

        assertThatThrownBy(() -> LogoImage.of(big))
                .isInstanceOfSatisfying(
                        InvalidLogoException.class,
                        e ->
                                assertThat(e.reason())
                                        .isEqualTo(InvalidLogoException.Reason.FILE_TOO_LARGE));
    }

    /** Decompression bomb: the size is read from the header; the pixels are never decoded. */
    @Test
    void US17_hugeDimensionsReadFromTheHeaderAreRejected() {
        byte[] bomb = TestImages.pngHeaderClaiming(20_000, 20_000);

        assertThatThrownBy(() -> LogoImage.of(bomb))
                .isInstanceOfSatisfying(
                        InvalidLogoException.class,
                        e ->
                                assertThat(e.reason())
                                        .isEqualTo(InvalidLogoException.Reason.IMAGE_TOO_LARGE));
    }

    @Test
    void US17_emptyFileIsUnsupported() {
        assertThatThrownBy(() -> LogoImage.of(new byte[0]))
                .isInstanceOf(InvalidLogoException.class);
    }
}
