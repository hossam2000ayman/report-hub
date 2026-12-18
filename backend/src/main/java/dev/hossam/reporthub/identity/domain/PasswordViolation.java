package dev.hossam.reporthub.identity.domain;

/**
 * Why a new password was refused; the API turns it into a {@code VALIDATION_FAILED} field error.
 */
public enum PasswordViolation {
    TOO_SHORT,
    TOO_LONG
}
