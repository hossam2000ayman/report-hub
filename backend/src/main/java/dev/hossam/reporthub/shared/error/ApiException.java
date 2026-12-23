package dev.hossam.reporthub.shared.error;

import java.util.List;
import java.util.Map;

/**
 * Thrown by application services for an expected business error, e.g. {@code new
 * ApiException(ErrorCode.DUPLICATE, "email already used")}. {@link GlobalExceptionHandler} turns it
 * into problem+json with the code's HTTP status.
 */
public class ApiException extends RuntimeException {

    private final ErrorCode code;
    private final List<FieldProblem> errors;
    private final Map<String, Object> properties;

    public ApiException(ErrorCode code, String detail) {
        this(code, detail, List.of());
    }

    public ApiException(ErrorCode code, String detail, List<FieldProblem> errors) {
        this(code, detail, errors, Map.of());
    }

    /**
     * @param properties extra problem members, e.g. {@code totalErrors} of a rejected upload or the
     *     {@code reason} of an unreadable file
     */
    public ApiException(
            ErrorCode code,
            String detail,
            List<FieldProblem> errors,
            Map<String, Object> properties) {
        super(detail);
        this.code = code;
        this.errors = List.copyOf(errors);
        this.properties = Map.copyOf(properties);
    }

    public Map<String, Object> properties() {
        return properties;
    }

    public ErrorCode code() {
        return code;
    }

    public List<FieldProblem> errors() {
        return errors;
    }
}
