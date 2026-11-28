package com.easyeat.config;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Red de seguridad fundacional de gobernanza de recursos del backend (Spec 029).
 * Preserva los invariantes compartidos heredados de Specs 017 y 028 (FR-008, D-03, D-08)
 * antes de evolucionar application.yml y Dockerfile en US1-US4.
 */
class BackendResourceGovernanceConfigurationTest {

    private static Map<String, Object> applicationYaml;

    @BeforeAll
    static void loadApplicationYaml() {
        Yaml yaml = new Yaml();
        try (InputStream in = BackendResourceGovernanceConfigurationTest.class
                .getResourceAsStream("/application.yml")) {
            assertThat(in).as("application.yml debe existir en el classpath").isNotNull();
            applicationYaml = yaml.load(in);
            assertThat(applicationYaml).isNotNull();
        } catch (Exception e) {
            throw new RuntimeException("Error al cargar application.yml", e);
        }
    }

    @Test
    @DisplayName("FR-008 / Spec 017: server.port debe preservar la expresión exacta ${PORT:8080}")
    void serverPortShouldPreserveSpec017Expression() {
        Map<String, Object> server = getSection(applicationYaml, "server");
        assertThat(server.get("port")).hasToString("${PORT:8080}");
    }

    @Test
    @DisplayName("FR-008 / D-03 / Spec 017: spring.datasource.hikari.* debe preservar enteros literales para relaxed binding")
    void hikariPoolPropertiesShouldPreserveIntegerLiterals() {
        Map<String, Object> spring = getSection(applicationYaml, "spring");
        Map<String, Object> datasource = getSection(spring, "datasource");
        Map<String, Object> hikari = getSection(datasource, "hikari");

        assertThat(hikari.get("maximum-pool-size"))
                .isInstanceOf(Integer.class)
                .isEqualTo(5);
        assertThat(hikari.get("minimum-idle"))
                .isInstanceOf(Integer.class)
                .isEqualTo(5);
        assertThat(hikari.get("connection-timeout"))
                .isInstanceOf(Integer.class)
                .isEqualTo(30000);
        assertThat(hikari.get("validation-timeout"))
                .isInstanceOf(Integer.class)
                .isEqualTo(5000);
    }

    @Test
    @DisplayName("FR-008 / Spec 028: server.compression.* debe preservar GZIP activo con umbral >= 1024 B y tipos JSON")
    void httpCompressionShouldPreserveSpec028Contract() {
        Map<String, Object> server = getSection(applicationYaml, "server");
        Map<String, Object> compression = getSection(server, "compression");

        assertThat(compression.get("enabled")).isEqualTo(Boolean.TRUE);
        assertThat(compression.get("min-response-size")).isInstanceOf(Integer.class);
        assertThat((Integer) compression.get("min-response-size")).isGreaterThanOrEqualTo(1024);

        String mimeTypes = String.valueOf(compression.get("mime-types"));
        assertThat(mimeTypes)
                .contains("application/json")
                .contains("application/problem+json");
    }

    @Test
    @DisplayName("FR-008 / Spec 017: Actuator debe exponer únicamente health y mantener show-details=when-authorized")
    void actuatorHealthExposureShouldPreserveSpec017SecurityInvariants() {
        Map<String, Object> management = getSection(applicationYaml, "management");
        Map<String, Object> endpoints = getSection(management, "endpoints");
        Map<String, Object> web = getSection(endpoints, "web");
        Map<String, Object> exposure = getSection(web, "exposure");

        assertThat(exposure.get("include")).hasToString("health");

        Map<String, Object> endpoint = getSection(management, "endpoint");
        Map<String, Object> health = getSection(endpoint, "health");

        assertThat(health.get("show-details")).hasToString("when-authorized");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> getSection(Map<String, Object> parent, String key) {
        assertThat(parent).containsKey(key);
        Object value = parent.get(key);
        assertThat(value).isInstanceOf(Map.class);
        return (Map<String, Object>) value;
    }
}
