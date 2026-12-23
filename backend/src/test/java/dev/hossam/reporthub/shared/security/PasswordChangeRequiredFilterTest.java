package dev.hossam.reporthub.shared.security;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.shared.error.ApiException;
import dev.hossam.reporthub.shared.error.ErrorCode;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.ModelAndView;

/** Spec F1 §3: with a temporary password, only "who am I", "change it" and "sign out" work. */
class PasswordChangeRequiredFilterTest {

    private final AtomicReference<Exception> resolved = new AtomicReference<>();
    private final PasswordChangeRequiredFilter filter =
            new PasswordChangeRequiredFilter((request, response, handler, ex) -> {
                resolved.set(ex);
                return new ModelAndView();
            });

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private static void signIn(boolean mustChangePassword) {
        SignedInUser user =
                new SignedInUser() {
                    public long id() {
                        return 7;
                    }

                    public String roleName() {
                        return Roles.VIEWER;
                    }

                    public Set<Long> siteIds() {
                        return Set.of();
                    }

                    public boolean mustChangePassword() {
                        return mustChangePassword;
                    }
                };
        SecurityContextHolder.getContext()
                .setAuthentication(
                        UsernamePasswordAuthenticationToken.authenticated(user, null, List.of()));
    }

    private boolean passes(String method, String path) throws Exception {
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(
                new MockHttpServletRequest(method, path), new MockHttpServletResponse(), chain);
        return chain.getRequest() != null;
    }

    @ParameterizedTest(name = "{0} {1} → passes={2}")
    @CsvSource({
        "GET,  /api/me,          true",
        "PUT,  /api/me/password, true",
        "POST, /api/auth/logout, true",
        "POST, /api/auth/login,  true", // signing in again (found by SignInTests)
        "GET,  /api/me/password, false", // exact method + path, not a prefix match
        "POST, /api/me,          false",
        "GET,  /api/users,       false",
        "GET,  /,                true", // the SPA itself must load to show the change page
        "GET,  /change-password, true",
    })
    void US02_temporaryPasswordAllowList(String method, String path, boolean expected)
            throws Exception {
        signIn(true);

        assertThat(passes(method, path)).isEqualTo(expected);
        if (!expected) {
            assertThat(((ApiException) resolved.get()).code())
                    .isEqualTo(ErrorCode.PASSWORD_CHANGE_REQUIRED);
        }
    }

    @ParameterizedTest
    @CsvSource({"GET, /api/users", "POST, /api/me"})
    void US02_userWithOwnPasswordIsNotBlocked(String method, String path) throws Exception {
        signIn(false);

        assertThat(passes(method, path)).isTrue();
    }
}
