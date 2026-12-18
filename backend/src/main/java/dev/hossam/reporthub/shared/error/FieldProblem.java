package dev.hossam.reporthub.shared.error;

/**
 * One entry of {@code errors[]} (the contract's {@code FieldError}). Named FieldProblem so it isn't
 * confused with Spring's own {@code FieldError}. Upload row numbers arrive with F4.
 *
 * @param column request field or file column header
 * @param code stable error code, e.g. {@code NotBlank} or {@code NOT_A_NUMBER}
 */
public record FieldProblem(String column, String code, String message) {}
