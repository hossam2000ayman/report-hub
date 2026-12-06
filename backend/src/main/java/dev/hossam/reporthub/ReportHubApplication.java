package dev.hossam.reporthub;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** ReportHub: one Spring Boot app, a modular monolith (ADR-001). */
@SpringBootApplication
public class ReportHubApplication {

    public static void main(String[] args) {
        SpringApplication.run(ReportHubApplication.class, args);
    }
}
