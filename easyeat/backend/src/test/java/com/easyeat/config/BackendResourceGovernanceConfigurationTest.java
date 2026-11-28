package com.easyeat.config;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

    @Test
    @DisplayName("FR-002 / D-02: server.tomcat.* debe acotar concurrencia y timeouts por defecto para 512 MB")
    void tomcatConcurrencyAndTimeoutsShouldHaveBounded512MbDefaults() {
        Map<String, Object> server = getSection(applicationYaml, "server");
        Map<String, Object> tomcat = getSection(server, "tomcat");
        Map<String, Object> threads = getSection(tomcat, "threads");

        assertThat(resolveDefaultInt(threads.get("max"))).isEqualTo(20);
        assertThat(resolveDefaultInt(threads.get("min-spare"))).isEqualTo(4);
        assertThat(resolveDefaultInt(tomcat.get("max-connections"))).isEqualTo(100);
        assertThat(resolveDefaultInt(tomcat.get("accept-count"))).isEqualTo(50);
        assertThat(resolveDefaultString(tomcat.get("connection-timeout"))).isEqualTo("15s");
        assertThat(resolveDefaultString(tomcat.get("keep-alive-timeout"))).isEqualTo("30s");
    }

    @Test
    @DisplayName("FR-002 / SC-005 / D-02: spring.task.execution.pool.* debe acotar el ejecutor @Async y rechazar con TaskRejectedException al exceder la cola")
    void asyncTaskExecutorShouldHaveBoundedDefaultsAndRejectOverflow() throws InterruptedException {
        Map<String, Object> spring = getSection(applicationYaml, "spring");
        Map<String, Object> task = getSection(spring, "task");
        Map<String, Object> execution = getSection(task, "execution");
        Map<String, Object> pool = getSection(execution, "pool");

        int coreSize = resolveDefaultInt(pool.get("core-size"));
        int maxSize = resolveDefaultInt(pool.get("max-size"));
        int queueCapacity = resolveDefaultInt(pool.get("queue-capacity"));
        boolean allowCoreThreadTimeout = Boolean.parseBoolean(resolveDefaultString(pool.get("allow-core-thread-timeout")));

        assertThat(coreSize).isEqualTo(2);
        assertThat(maxSize).isEqualTo(4);
        assertThat(queueCapacity).isEqualTo(50);
        assertThat(allowCoreThreadTimeout).isTrue();

        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(coreSize);
        executor.setMaxPoolSize(maxSize);
        executor.setQueueCapacity(queueCapacity);
        executor.setAllowCoreThreadTimeOut(allowCoreThreadTimeout);
        executor.setThreadNamePrefix("async-governance-test-");
        executor.initialize();

        CountDownLatch blocker = new CountDownLatch(1);
        CountDownLatch workersStarted = new CountDownLatch(maxSize);
        try {
            int saturationCount = maxSize + queueCapacity;
            for (int i = 0; i < saturationCount; i++) {
                executor.execute(() -> {
                    workersStarted.countDown();
                    try {
                        blocker.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            }
            assertThat(workersStarted.await(5, TimeUnit.SECONDS)).isTrue();

            assertThatThrownBy(() -> executor.execute(() -> {
            })).isInstanceOf(TaskRejectedException.class);
        } finally {
            blocker.countDown();
            executor.shutdown();
        }
    }

    private static int resolveDefaultInt(Object rawValue) {
        return Integer.parseInt(resolveDefaultString(rawValue));
    }

    private static String resolveDefaultString(Object rawValue) {
        assertThat(rawValue).isNotNull();
        String text = String.valueOf(rawValue).trim();
        if (text.startsWith("${") && text.endsWith("}") && text.contains(":")) {
            return text.substring(text.indexOf(':') + 1, text.length() - 1);
        }
        return text;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> getSection(Map<String, Object> parent, String key) {
        assertThat(parent).containsKey(key);
        Object value = parent.get(key);
        assertThat(value).isInstanceOf(Map.class);
        return (Map<String, Object>) value;
    }
}
