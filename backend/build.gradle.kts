plugins {
    java
    jacoco
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spring.dependency.management)
    alias(libs.plugins.spotless)
}

group = "dev.hossam"
version = "1.0.0"

java { toolchain { languageVersion = JavaLanguageVersion.of(25) } }

repositories { mavenCentral() }

dependencyManagement {
    imports { mavenBom(libs.spring.modulith.bom.get().toString()) }
}

dependencies {
    implementation(libs.spring.boot.starter.webmvc)
    implementation(libs.spring.boot.starter.validation)
    implementation(libs.spring.boot.starter.actuator)
    implementation(libs.spring.boot.starter.data.jpa)
    implementation(libs.spring.boot.starter.flyway)
    implementation(libs.spring.boot.starter.security)
    implementation(libs.spring.boot.starter.session.jdbc) // sessions in PostgreSQL (ADR-003)
    implementation(libs.spring.modulith.starter.core)
    implementation(libs.flyway.database.postgresql)
    implementation(libs.poi.ooxml) // Excel: empty templates (F3.2), streaming upload parsing (F4)
    implementation(libs.commons.csv) // CSV uploads, RFC 4180 (F4)
    implementation(libs.openhtmltopdf.pdfbox) // PDF report: HTML -> PDF (ADR-005, F6)
    implementation(libs.openhtmltopdf.rtl) // ICU bidi + Arabic shaping in the PDF
    implementation(libs.openhtmltopdf.svg) // SVG charts in the PDF (Batik)
    implementation(libs.thymeleaf) // report template, engine only (spec F6 D-3)
    implementation(libs.jfreechart) // PDF charts (F6.1b), LGPL, unmodified
    implementation(libs.batik.svggen) // charts as SVG (Apache-2.0; JFreeSVG is GPL, ADR-005 update)
    implementation(libs.postgresql) // compile scope: DatabaseTlsGuard checks URLs with the driver's own parser

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.spring.boot.testcontainers)
    testImplementation(libs.spring.modulith.starter.test)
    testImplementation(libs.testcontainers.postgresql)
    testImplementation(libs.testcontainers.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<Test> { useJUnitPlatform() }

// The 10 MB upload test runs alone with a small heap (NFR-02, spec F4.2); the normal test task skips it.
tasks.test { useJUnitPlatform { excludeTags("memory", "performance") } }

val memoryTest = tasks.register<Test>("memoryTest") {
    description = "NFR-02: a 10 MB, 50,000-row xlsx read and validated twice with a 384 MB heap."
    group = "verification"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform { includeTags("memory") }
    maxHeapSize = "384m"
    shouldRunAfter(tasks.test)
}

// NFR-01: the full demo seed (~936,000 rows through the real upload path), then the dashboard timed.
val performanceTest = tasks.register<Test>("performanceTest") {
    description = "NFR-01: dashboard on the full demo data answers in < 200 ms on the server."
    group = "verification"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform { includeTags("performance") }
    shouldRunAfter(tasks.test, memoryTest)
}

// Business requirements section 9: at least 70 % line coverage of the domain packages (validation, KPIs, severity).
val domainClasses =
    sourceSets.main.get().output.classesDirs.asFileTree.matching { include("**/domain/**") }

tasks.jacocoTestReport {
    dependsOn(tasks.test)
    classDirectories.setFrom(domainClasses)
}

tasks.jacocoTestCoverageVerification {
    dependsOn(tasks.test)
    classDirectories.setFrom(domainClasses)
    violationRules {
        rule {
            limit {
                counter = "LINE"
                minimum = "0.70".toBigDecimal()
            }
        }
    }
}

tasks.check {
    dependsOn(memoryTest, performanceTest, tasks.jacocoTestReport, tasks.jacocoTestCoverageVerification)
}

spotless {
    java {
        googleJavaFormat(libs.versions.google.java.format.get()).aosp() // 4-space indent (.editorconfig)
        removeUnusedImports()
        trimTrailingWhitespace()
        endWithNewline()
    }
    kotlinGradle {
        target("*.gradle.kts")
        trimTrailingWhitespace()
        endWithNewline()
    }
}
