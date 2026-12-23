package dev.hossam.reporthub.shared.error;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One entry of {@code errors[]} (the contract's {@code FieldError}). Named FieldProblem so it isn't
 * confused with Spring's own {@code FieldError}.
 *
 * @param row the file's row number, for upload errors only (absent otherwise)
 * @param column request field or file column header
 * @param code stable error code, e.g. {@code NotBlank} or {@code NOT_A_NUMBER}
 * @param value the bad cell (uploads only, at most 50 characters)
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FieldProblem(Integer row, String column, String code, String message, String value) {

    public FieldProblem(String column, String code, String message) {
        this(null, column, code, message, null);
    }
}
