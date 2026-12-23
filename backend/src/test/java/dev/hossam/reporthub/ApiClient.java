package dev.hossam.reporthub;

import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

/**
 * Talks to the real server like the SPA will: keeps cookies between calls and, for POST/PUT, copies
 * the {@code XSRF-TOKEN} cookie into the {@code X-XSRF-TOKEN} header (ADR-003).
 */
public class ApiClient {

    private final RestClient http;
    private final String baseUrl;
    private final Map<String, String> cookies = new LinkedHashMap<>();
    private final Map<String, String> headers = new LinkedHashMap<>();

    public ApiClient(int port) {
        this.baseUrl = "http://localhost:" + port;
        this.http = RestClient.builder().baseUrl(baseUrl).build();
    }

    /** Sends this header on every following request, e.g. X-Forwarded-For as a proxy would. */
    public ApiClient withHeader(String name, String value) {
        headers.put(name, value);
        return this;
    }

    public record Response(int status, HttpHeaders headers, String body) {

        public <T> T json(String path) {
            return JsonPath.read(body, path);
        }

        /** The raw Set-Cookie header for one cookie, e.g. to check HttpOnly and SameSite. */
        public String setCookie(String name) {
            return headers.getOrEmpty(HttpHeaders.SET_COOKIE).stream()
                    .filter(c -> c.startsWith(name + "="))
                    .findFirst()
                    .orElse(null);
        }
    }

    public Response get(String path) {
        return send(HttpMethod.GET, path, null, false);
    }

    /** A GET whose path is sent byte for byte (e.g. %61), not encoded again by the client. */
    public Response getRaw(String rawPath) {
        return send(HttpMethod.GET, URI.create(baseUrl + rawPath), null, false);
    }

    public Response post(String path, String json) {
        return send(HttpMethod.POST, path, json, true);
    }

    public Response put(String path, String json) {
        return send(HttpMethod.PUT, path, json, true);
    }

    /** A multipart PUT with one file part, like a browser file upload (with the CSRF header). */
    public Response putFile(String path, String part, String fileName, byte[] bytes, String type) {
        var file =
                new org.springframework.core.io.ByteArrayResource(bytes) {
                    @Override
                    public String getFilename() {
                        return fileName;
                    }
                };
        var form = new org.springframework.util.LinkedMultiValueMap<String, Object>();
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(type));
        form.add(part, new org.springframework.http.HttpEntity<>(file, headers));
        var request =
                http.method(HttpMethod.PUT)
                        .uri(URI.create(baseUrl).resolve(path))
                        .contentType(MediaType.MULTIPART_FORM_DATA)
                        .body(form);
        this.headers.forEach(request::header);
        if (!cookies.isEmpty()) {
            request.header(HttpHeaders.COOKIE, cookieHeader());
        }
        if (cookies.containsKey("XSRF-TOKEN")) {
            request.header("X-XSRF-TOKEN", cookies.get("XSRF-TOKEN"));
        }
        return request.exchange((req, res) -> {
            byte[] body = res.getBody().readAllBytes();
            remember(res.getHeaders().getOrEmpty(HttpHeaders.SET_COOKIE));
            return new Response(
                    res.getStatusCode().value(),
                    res.getHeaders(),
                    new String(body, StandardCharsets.UTF_8));
        });
    }

    /**
     * A multipart POST like the upload form: text fields plus one file part.
     *
     * @param withCsrf {@code false} to forge a request from another website
     */
    public Response postFile(
            String path,
            Map<String, String> fields,
            String part,
            String fileName,
            byte[] bytes,
            String type,
            boolean withCsrf) {
        var form = new org.springframework.util.LinkedMultiValueMap<String, Object>();
        fields.forEach(form::add);
        if (bytes != null) {
            var file =
                    new org.springframework.core.io.ByteArrayResource(bytes) {
                        @Override
                        public String getFilename() {
                            return fileName;
                        }
                    };
            var partHeaders = new HttpHeaders();
            partHeaders.setContentType(MediaType.parseMediaType(type));
            form.add(part, new org.springframework.http.HttpEntity<>(file, partHeaders));
        }
        var request =
                http.method(HttpMethod.POST)
                        .uri(URI.create(baseUrl).resolve(path))
                        .contentType(MediaType.MULTIPART_FORM_DATA)
                        .body(form);
        this.headers.forEach(request::header);
        if (!cookies.isEmpty()) {
            request.header(HttpHeaders.COOKIE, cookieHeader());
        }
        if (withCsrf && cookies.containsKey("XSRF-TOKEN")) {
            request.header("X-XSRF-TOKEN", cookies.get("XSRF-TOKEN"));
        }
        return request.exchange((req, res) -> {
            byte[] body = res.getBody().readAllBytes();
            remember(res.getHeaders().getOrEmpty(HttpHeaders.SET_COOKIE));
            return new Response(
                    res.getStatusCode().value(),
                    res.getHeaders(),
                    new String(body, StandardCharsets.UTF_8));
        });
    }

    /** A GET that keeps the raw bytes of the answer (images, files). */
    public byte[] getBytes(String path) {
        var request = http.method(HttpMethod.GET).uri(URI.create(baseUrl).resolve(path));
        if (!cookies.isEmpty()) {
            request.header(HttpHeaders.COOKIE, cookieHeader());
        }
        return request.exchange((req, res) -> res.getBody().readAllBytes());
    }

    /** A binary answer (a PDF): status, headers and the exact bytes. */
    public record BinaryResponse(int status, HttpHeaders headers, byte[] body) {}

    /** A JSON POST (with the CSRF header) whose answer is kept as bytes. */
    public BinaryResponse postForBytes(String path, String json) {
        var request =
                http.method(HttpMethod.POST)
                        .uri(URI.create(baseUrl).resolve(path))
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(json);
        headers.forEach(request::header);
        if (!cookies.isEmpty()) {
            request.header(HttpHeaders.COOKIE, cookieHeader());
        }
        if (cookies.containsKey("XSRF-TOKEN")) {
            request.header("X-XSRF-TOKEN", cookies.get("XSRF-TOKEN"));
        }
        return request.exchange((req, res) -> {
            byte[] body = res.getBody().readAllBytes();
            remember(res.getHeaders().getOrEmpty(HttpHeaders.SET_COOKIE));
            return new BinaryResponse(res.getStatusCode().value(), res.getHeaders(), body);
        });
    }

    public Response delete(String path) {
        return send(HttpMethod.DELETE, path, null, true);
    }

    /** A DELETE without the CSRF header, like a request forged by another website. */
    public Response deleteWithoutCsrf(String path) {
        return send(HttpMethod.DELETE, path, null, false);
    }

    public Response putWithoutCsrf(String path, String json) {
        return send(HttpMethod.PUT, path, json, false);
    }

    /** A POST that leaves out the CSRF header, like a request forged by another website. */
    public Response postWithoutCsrf(String path, String json) {
        return send(HttpMethod.POST, path, json, false);
    }

    public Response signIn(String email, String password) {
        get("/api/me"); // CSRF bootstrap, exactly as the SPA does on start
        return post(
                "/api/auth/login",
                "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
    }

    public String cookie(String name) {
        return cookies.get(name);
    }

    private Response send(HttpMethod method, String path, String json, boolean withCsrf) {
        return send(method, URI.create(baseUrl).resolve(path), json, withCsrf);
    }

    private Response send(HttpMethod method, URI uri, String json, boolean withCsrf) {
        var request = http.method(method).uri(uri);
        headers.forEach(request::header);
        if (!cookies.isEmpty()) {
            request.header(HttpHeaders.COOKIE, cookieHeader());
        }
        if (withCsrf && cookies.containsKey("XSRF-TOKEN")) {
            request.header("X-XSRF-TOKEN", cookies.get("XSRF-TOKEN"));
        }
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).body(json);
        }
        return request.exchange((req, res) -> {
            byte[] bytes = res.getBody().readAllBytes();
            remember(res.getHeaders().getOrEmpty(HttpHeaders.SET_COOKIE));
            return new Response(
                    res.getStatusCode().value(),
                    res.getHeaders(),
                    new String(bytes, StandardCharsets.UTF_8));
        });
    }

    private void remember(List<String> setCookies) {
        for (String setCookie : setCookies) {
            String pair = setCookie.split(";", 2)[0];
            String name = pair.substring(0, pair.indexOf('='));
            String value = pair.substring(pair.indexOf('=') + 1);
            boolean deleted = value.isEmpty() || setCookie.contains("Max-Age=0");
            if (deleted) {
                cookies.remove(name);
            } else {
                cookies.put(name, value);
            }
        }
    }

    private String cookieHeader() {
        return String.join(
                "; ",
                cookies.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).toList());
    }
}
