package dev.hossam.reporthub.datasets.domain;

/** Which header set a file uses: English or Arabic (BR-03 accepts either on upload). */
public enum HeaderLanguage {
    EN,
    AR;

    public String header(TemplateColumn column) {
        return this == AR ? column.headerAr() : column.headerEn();
    }
}
