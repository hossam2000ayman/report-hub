package dev.hossam.reporthub.datasets.domain;

import org.springframework.modulith.NamedInterface;

/** Which header set a file uses: English or Arabic (BR-03 accepts either on upload). */
@NamedInterface("model")
public enum HeaderLanguage {
    EN,
    AR;

    public String header(TemplateColumn column) {
        return this == AR ? column.headerAr() : column.headerEn();
    }
}
