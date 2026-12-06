package dev.hossam.reporthub;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.docs.Documenter;

/**
 * ADR-001: modules talk only through application services or events. Fails the build on a
 * violation.
 */
class ModularityTests {

    private final ApplicationModules modules = ApplicationModules.of(ReportHubApplication.class);

    @Test
    void ADR001_moduleBoundariesAreRespected() {
        modules.verify();
    }

    @Test
    void writesModuleDocumentation() {
        // Generates PlantUML/Asciidoc module diagrams into build/spring-modulith-docs
        new Documenter(modules).writeDocumentation();
    }
}
