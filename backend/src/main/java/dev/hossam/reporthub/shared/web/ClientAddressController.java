package dev.hossam.reporthub.shared.web;

import dev.hossam.reporthub.shared.security.Roles;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * D1 security review: which address does the login rate limit see behind Render's proxies? Tomcat's
 * RemoteIpValve has already run: {@code getRemoteAddr()} is the resolved client, X-Forwarded-For
 * holds only the entries left of it, X-Forwarded-By the proxies it trusted. An admin compares this
 * from two networks after a deploy (docs/runbook.md). Only the caller's own request; nothing is
 * logged or stored.
 */
@RestController
class ClientAddressController {

    /** Contract {@code ClientAddress}. */
    record ClientAddress(
            String resolvedAddress,
            String forwardedFor,
            String trustedProxies,
            String cfConnectingIp,
            String trueClientIp) {}

    @GetMapping("/api/diagnostics/client-address")
    @PreAuthorize(Roles.ADMIN_ONLY)
    ResponseEntity<ClientAddress> clientAddress(HttpServletRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        new ClientAddress(
                                request.getRemoteAddr(),
                                request.getHeader("X-Forwarded-For"),
                                request.getHeader("X-Forwarded-By"),
                                request.getHeader("CF-Connecting-IP"),
                                request.getHeader("True-Client-IP")));
    }
}
