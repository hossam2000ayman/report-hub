package dev.hossam.reporthub.identity.api;

import jakarta.validation.constraints.NotBlank;

/**
 * Body of {@code PUT /api/me/password} (contract: {@code ChangePasswordRequest}). Length rules are
 * checked by the service, so every refusal carries the same field codes.
 */
record ChangePasswordRequest(@NotBlank String currentPassword, @NotBlank String newPassword) {

    /** Never print the passwords. */
    @Override
    public String toString() {
        return "ChangePasswordRequest[***]";
    }
}
