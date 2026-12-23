package dev.hossam.reporthub.shared.error;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns every exception into RFC 9457 problem+json with a stable {@code code}.
 *
 * <p>Spring MVC's own errors (bad JSON, unknown path, wrong method...) are built by the parent
 * class; {@link #createResponseEntity} adds our code to them. Security errors arrive here too:
 * {@code shared.security} hands them over, so there is only one error format.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ProblemDetail> handleApi(ApiException ex) {
        ProblemDetail problem = Problems.of(ex.code(), ex.getMessage(), ex.errors());
        ex.properties().forEach(problem::setProperty);
        if (ex.code() == ErrorCode.SERVER_BUSY || ex.code() == ErrorCode.REPORT_IN_PROGRESS) {
            String seconds = ex.code() == ErrorCode.SERVER_BUSY ? "10" : "5"; // spec F6 D-2
            return ResponseEntity.status(problem.getStatus())
                    .header(HttpHeaders.RETRY_AFTER, seconds)
                    .body(problem);
        }
        return respond(problem);
    }

    /** 429 with {@code Retry-After} in seconds (api-conventions, spec F1 §3 rate limit). */
    @ExceptionHandler(TooManyAttemptsException.class)
    ResponseEntity<ProblemDetail> handleTooManyAttempts(TooManyAttemptsException ex) {
        ProblemDetail problem = Problems.of(ex.code(), ex.getMessage());
        return ResponseEntity.status(problem.getStatus())
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.retryAfterSeconds()))
                .body(problem);
    }

    /**
     * Wrong password, unknown email and deactivated user (BR-14) get the very same answer, so
     * nobody can find out which emails have accounts.
     */
    @ExceptionHandler({BadCredentialsException.class, DisabledException.class})
    ResponseEntity<ProblemDetail> handleBadCredentials(AuthenticationException ex) {
        return respond(Problems.of(ErrorCode.BAD_CREDENTIALS, "Email or password is incorrect."));
    }

    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<ProblemDetail> handleNotAuthenticated(AuthenticationException ex) {
        return respond(Problems.of(ErrorCode.NOT_AUTHENTICATED, "Sign in to continue."));
    }

    @ExceptionHandler(CsrfException.class)
    ResponseEntity<ProblemDetail> handleCsrf(CsrfException ex) {
        return respond(Problems.of(ErrorCode.CSRF_INVALID, "Missing or invalid CSRF token."));
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ProblemDetail> handleAccessDenied(AccessDeniedException ex) {
        return respond(Problems.of(ErrorCode.ACCESS_DENIED, "You don't have access to this."));
    }

    /** Anything unexpected: log it with the stack trace, but never send internals to the client. */
    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> handleUnexpected(Exception ex) {
        log.error("Unexpected error", ex);
        return respond(Problems.of(ErrorCode.INTERNAL_ERROR, "Something went wrong."));
    }

    /** Bean Validation on a request body: one {@code errors[]} entry per invalid field. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request) {
        List<FieldProblem> errors =
                ex.getBindingResult().getFieldErrors().stream()
                        .map(e ->
                                new FieldProblem(e.getField(), e.getCode(), e.getDefaultMessage()))
                        .toList();
        ProblemDetail problem =
                Problems.of(ErrorCode.VALIDATION_FAILED, "Some fields are invalid.", errors);
        return new ResponseEntity<>(problem, headers, problem.getStatus());
    }

    /**
     * Constraints on query parameters or path variables (e.g. {@code size} max 100): one {@code
     * errors[]} entry per parameter, named as in the URL.
     */
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request) {
        List<FieldProblem> errors =
                ex.getParameterValidationResults().stream()
                        .flatMap(result ->
                                result.getResolvableErrors().stream()
                                        .map(error ->
                                                new FieldProblem(
                                                        result.getMethodParameter()
                                                                .getParameterName(),
                                                        mostGeneralCode(error.getCodes()),
                                                        error.getDefaultMessage())))
                        .toList();
        ProblemDetail problem =
                Problems.of(ErrorCode.VALIDATION_FAILED, "Some parameters are invalid.", errors);
        return new ResponseEntity<>(problem, headers, problem.getStatus());
    }

    /**
     * A chunked body that went past the limit while Jackson read it (RequestBodyLimitFilter): 413,
     * not 400. Any other unreadable body stays the parent's 400.
     */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t.getClass().getSimpleName().equals("BodyTooLargeException")) {
                ProblemDetail problem =
                        Problems.of(ErrorCode.REQUEST_TOO_LARGE, "The request body is too large.");
                return new ResponseEntity<>(problem, headers, problem.getStatus());
            }
        }
        return super.handleHttpMessageNotReadable(ex, headers, status, request);
    }

    /** Spring lists codes from specific ("Max.list.size") to general ("Max"); we want "Max". */
    private static String mostGeneralCode(String[] codes) {
        return codes == null || codes.length == 0 ? "Invalid" : codes[codes.length - 1];
    }

    /** Spring MVC's built-in errors get our type, title and code too. */
    @Override
    protected ResponseEntity<Object> createResponseEntity(
            Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        if (body instanceof ProblemDetail problem && problem.getProperties() == null) {
            Problems.withCode(problem, codeFor(statusCode), List.of());
        }
        return super.createResponseEntity(body, headers, statusCode, request);
    }

    private static ErrorCode codeFor(HttpStatusCode status) {
        return switch (status.value()) {
            case 404 -> ErrorCode.NOT_FOUND;
            case 413 -> ErrorCode.FILE_TOO_LARGE;
            case 415 -> ErrorCode.UNSUPPORTED_FILE_TYPE;
            default ->
                    status.is5xxServerError()
                            ? ErrorCode.INTERNAL_ERROR
                            : ErrorCode.VALIDATION_FAILED; // other 4xx: the request itself is wrong
        };
    }

    private static ResponseEntity<ProblemDetail> respond(ProblemDetail problem) {
        return ResponseEntity.status(problem.getStatus()).body(problem);
    }
}
