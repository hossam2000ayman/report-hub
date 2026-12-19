package dev.hossam.reporthub.datasets.domain;

import org.springframework.modulith.NamedInterface;

/** Operator of a PCT_OUTSIDE row limit (contract {@code CompareOp}). */
@NamedInterface("model")
public enum CompareOp {
    GT,
    GTE,
    LT,
    LTE
}
