package dev.hossam.reporthub.demo;

import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * NFR-06 / business success metric "a client logs in with the demo account and gets a PDF in under
 * a minute without help": what the sign-in banner shows. Public on purpose, and only in the local
 * and demo profiles; in prod this endpoint doesn't exist (404). The admin is never listed: its
 * password is a separate secret.
 */
@RestController
@Profile({"local", "demo"})
class DemoInfoController {

    private final DemoProperties properties;
    private final DemoSeeder seeder;

    DemoInfoController(DemoProperties properties, DemoSeeder seeder) {
        this.properties = properties;
        this.seeder = seeder;
    }

    record Account(String email, String role) {}

    /** Contract {@code DemoInfo}. */
    record DemoInfo(List<Account> accounts, String password, String resetsAt, String timezone) {}

    @GetMapping("/api/demo")
    @PreAuthorize("permitAll()") // public: the demo password is meant to be shown
    ResponseEntity<DemoInfo> info() {
        if (!properties.hasPassword()) {
            return ResponseEntity.notFound().build(); // no seeded accounts to offer
        }
        return ResponseEntity.ok(
                new DemoInfo(
                        List.of(
                                new Account(DemoSeeder.UPLOADER_EMAIL, "UPLOADER"),
                                new Account(DemoSeeder.VIEWER_EMAIL, "VIEWER")),
                        properties.password(),
                        properties.resetAt(),
                        seeder.zone().getId()));
    }
}
