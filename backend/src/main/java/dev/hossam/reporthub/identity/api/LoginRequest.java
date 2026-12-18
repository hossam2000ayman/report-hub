package dev.hossam.reporthub.identity.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Body of {@code POST /api/auth/login} (contract: {@code LoginRequest}). */
record LoginRequest(
        @NotBlank @Size(max = 254) String email, @NotBlank @Size(max = 72) String password) {

    /** Never print the password, e.g. in a validation log. */
    @Override
    public String toString() {
        return "LoginRequest[email=" + email + "]";
    }
}
