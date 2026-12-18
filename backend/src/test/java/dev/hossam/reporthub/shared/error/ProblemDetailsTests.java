package dev.hossam.reporthub.shared.error;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * RFC 9457 problem+json with a stable {@code code} (docs/api-conventions.md). No Spring context.
 */
class ProblemDetailsTests {

    private final MockMvc mvc =
            MockMvcBuilders.standaloneSetup(new TestController())
                    .setControllerAdvice(new GlobalExceptionHandler())
                    .build();

    @Test
    void validationErrorIs400WithFieldErrors() throws Exception {
        mvc.perform(
                        post("/test/users")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"displayName\": \"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors[0].column").value("displayName"))
                .andExpect(jsonPath("$.errors[0].code").value("NotBlank"));
    }

    @Test
    void unreadableBodyIs400ValidationFailed() throws Exception {
        mvc.perform(post("/test/users").contentType(MediaType.APPLICATION_JSON).content("{oops"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void apiExceptionKeepsItsCode() throws Exception {
        mvc.perform(get("/test/duplicate"))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("DUPLICATE"))
                .andExpect(jsonPath("$.type").value("https://reporthub.dev/problems/duplicate"))
                .andExpect(jsonPath("$.detail").value("email already used"));
    }

    @Test
    void unexpectedErrorIs500InternalErrorWithoutStackTrace() throws Exception {
        mvc.perform(get("/test/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(content().string(not(containsString("secret-internal-detail"))))
                .andExpect(content().string(not(containsString("IllegalStateException"))));
    }

    @RestController
    static class TestController {

        record NewUser(@NotBlank @Size(max = 100) String displayName) {}

        @PostMapping("/test/users")
        void create(@Valid @RequestBody NewUser body) {}

        @GetMapping("/test/duplicate")
        void duplicate() {
            throw new ApiException(ErrorCode.DUPLICATE, "email already used");
        }

        @GetMapping("/test/boom")
        void boom() {
            throw new IllegalStateException("secret-internal-detail");
        }
    }
}
