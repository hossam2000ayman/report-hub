package dev.hossam.reporthub.ingestion.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Spec F4 §2: the file name is client data, kept only as a label. */
class UploadFileNameTest {

    @Test
    void US06_pathControlAndBidiCharactersRemoved() {
        assertThat(UploadFileName.clean("C:\\Users\\sara\\climate.xlsx")).isEqualTo("climate.xlsx");
        assertThat(UploadFileName.clean("../../etc/passwd")).isEqualTo("passwd");
        assertThat(UploadFileName.clean("oct\u0000\u0007.xlsx")).isEqualTo("oct.xlsx");
        // a right-to-left override would make "xslx.exe" display as an Excel file
        assertThat(UploadFileName.clean("report\u202Exslx.exe")).isEqualTo("reportxslx.exe");
        assertThat(UploadFileName.clean("مناخ أكتوبر.csv")).isEqualTo("مناخ أكتوبر.csv");
    }

    @Test
    void US06_emptyNamesAndLongNames() {
        assertThat(UploadFileName.clean(null)).isEqualTo("upload");
        assertThat(UploadFileName.clean("  /  ")).isEqualTo("upload");
        assertThat(UploadFileName.clean("a".repeat(300) + ".xlsx")).hasSize(255);
    }
}
