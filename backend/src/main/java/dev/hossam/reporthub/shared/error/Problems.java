package dev.hossam.reporthub.shared.error;

import java.util.List;
import org.springframework.http.ProblemDetail;

/** The one place that builds a problem+json body, so every error has the same shape. */
public final class Problems {

    private Problems() {}

    public static ProblemDetail of(ErrorCode code, String detail) {
        return of(code, detail, List.of());
    }

    public static ProblemDetail of(ErrorCode code, String detail, List<FieldProblem> errors) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(code.status(), detail);
        return withCode(problem, code, errors);
    }

    /** Adds our type, title and {@code code} to a ProblemDetail Spring MVC already built. */
    static ProblemDetail withCode(
            ProblemDetail problem, ErrorCode code, List<FieldProblem> errors) {
        problem.setType(code.type());
        problem.setTitle(code.title());
        problem.setProperty("code", code.name());
        if (!errors.isEmpty()) {
            problem.setProperty("errors", errors);
        }
        return problem;
    }
}
