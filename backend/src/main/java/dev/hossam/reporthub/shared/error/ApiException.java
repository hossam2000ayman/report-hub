package dev.hossam.reporthub.shared.error;

import java.util.List;

/**
 * Thrown by application services for an expected business error, e.g. {@code new
 * ApiException(ErrorCode.DUPLICATE, "email already used")}. {@link GlobalExceptionHandler} turns it
 * into problem+json with the code's HTTP status.
 */
public class ApiException extends RuntimeException {

    private final ErrorCode code;
    private final List<FieldProblem> errors;

    public ApiException(ErrorCode code, String detail) {
        this(code, detail, List.of());
    }

    public ApiException(ErrorCode code, String detail, List<FieldProblem> errors) {
        super(detail);
        this.code = code;
        this.errors = List.copyOf(errors);
    }

    public ErrorCode code() {
        return code;
    }

    public List<FieldProblem> errors() {
        return errors;
    }
}
