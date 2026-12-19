package dev.hossam.reporthub.datasets.domain;

/** Writes the empty Excel file for a template (US-05); {@code infra} implements it with POI. */
public interface EmptyTemplateFile {

    /** An .xlsx with one sheet whose row 1 holds the headers in {@code language}. */
    byte[] write(Template template, HeaderLanguage language);
}
