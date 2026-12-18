package dev.hossam.reporthub.shared.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * DNS rebinding guard for the local management port: a page from another site that tricks the
 * browser into calling 127.0.0.1 still sends its own host name, so it is refused.
 */
class LocalhostOnlyFilterTest {

    private final LocalhostOnlyFilter filter = new LocalhostOnlyFilter();

    @ParameterizedTest
    @ValueSource(
            strings = {"localhost", "localhost:8081", "127.0.0.1", "127.0.0.1:8081", "[::1]:8081"})
    void localHostNamesPass(String host) throws Exception {
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request(host), new MockHttpServletResponse(), chain);

        assertThat(chain.getRequest()).isNotNull(); // reached the endpoint
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "evil.example",
                "evil.example:8081",
                "localhost.evil.example",
                "10.0.0.5:8081",
                ""
            })
    void otherHostNamesAreRefused(String host) throws Exception {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request(host), response, chain);

        assertThat(chain.getRequest()).isNull(); // never reached the endpoint
        assertThat(response.getStatus()).isEqualTo(403);
    }

    private static MockHttpServletRequest request(String host) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/actuator/mappings");
        request.addHeader("Host", host);
        return request;
    }
}
