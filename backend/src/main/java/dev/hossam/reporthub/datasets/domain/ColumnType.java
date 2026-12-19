package dev.hossam.reporthub.datasets.domain;

import org.springframework.modulith.NamedInterface;

/** Type of a template column (contract {@code ColumnType}); checked per cell on upload (F4). */
@NamedInterface("model")
public enum ColumnType {
    NUMBER,
    DATE,
    TEXT
}
