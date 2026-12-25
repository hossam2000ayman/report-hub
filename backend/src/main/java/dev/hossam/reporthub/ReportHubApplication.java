package dev.hossam.reporthub;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.actuate.autoconfigure.web.ManagementContextConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationExcludeFilter;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.ComponentScan.Filter;
import org.springframework.context.annotation.FilterType;

/**
 * ReportHub: one Spring Boot app, a modular monolith (ADR-001).
 *
 * <p>The scan is Spring Boot's default (its two CUSTOM filters) plus one rule: skip configuration
 * meant for the separate management server. Boot loads that itself from the {@code .imports} file;
 * scanned, it would also apply to the public port and refuse every visitor's host name.
 */
@SpringBootApplication
@ComponentScan(
        excludeFilters = {
            @Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class),
            @Filter(type = FilterType.CUSTOM, classes = AutoConfigurationExcludeFilter.class),
            @Filter(type = FilterType.ANNOTATION, classes = ManagementContextConfiguration.class)
        })
public class ReportHubApplication {

    public static void main(String[] args) {
        SpringApplication.run(ReportHubApplication.class, args);
    }
}
