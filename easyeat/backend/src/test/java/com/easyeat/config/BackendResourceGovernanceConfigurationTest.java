package com.easyeat.config;

import com.easyeat.EasyEatApplication;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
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

    @Test
    @DisplayName("FR-003 / SC-003 / D-03: application.yml debe parametrizar Tomcat, @Async y caché de sesiones preservando defaults sin env vars")
    void governancePropertiesShouldDeclare12FactorPlaceholdersAndPreserveDefaults() throws IOException {
        Map<String, Object> server = getSection(applicationYaml, "server");
        Map<String, Object> tomcat = getSection(server, "tomcat");
        Map<String, Object> threads = getSection(tomcat, "threads");

        assertThat(threads.get("max")).hasToString("${SERVER_TOMCAT_THREADS_MAX:20}");
        assertThat(threads.get("min-spare")).hasToString("${SERVER_TOMCAT_THREADS_MIN_SPARE:4}");
        assertThat(tomcat.get("max-connections")).hasToString("${SERVER_TOMCAT_MAX_CONNECTIONS:100}");
        assertThat(tomcat.get("accept-count")).hasToString("${SERVER_TOMCAT_ACCEPT_COUNT:50}");
        assertThat(tomcat.get("connection-timeout")).hasToString("${SERVER_TOMCAT_CONNECTION_TIMEOUT:15s}");
        assertThat(tomcat.get("keep-alive-timeout")).hasToString("${SERVER_TOMCAT_KEEP_ALIVE_TIMEOUT:30s}");

        Map<String, Object> spring = getSection(applicationYaml, "spring");
        Map<String, Object> task = getSection(spring, "task");
        Map<String, Object> execution = getSection(task, "execution");
        Map<String, Object> pool = getSection(execution, "pool");

        assertThat(pool.get("core-size")).hasToString("${SPRING_TASK_EXECUTION_POOL_CORE_SIZE:2}");
        assertThat(pool.get("max-size")).hasToString("${SPRING_TASK_EXECUTION_POOL_MAX_SIZE:4}");
        assertThat(pool.get("queue-capacity")).hasToString("${SPRING_TASK_EXECUTION_POOL_QUEUE_CAPACITY:50}");

        Map<String, Object> app = getSection(applicationYaml, "app");
        Map<String, Object> cache = getSection(app, "cache");
        Map<String, Object> userSession = getSection(cache, "user-session");
        assertThat(userSession.get("max-size")).hasToString("${APP_CACHE_USER_SESSION_MAX_SIZE:2000}");

        StandardEnvironment defaultEnv = loadEnvironmentWithEnvOverrides(Map.of());
        assertThat(defaultEnv.getProperty("server.tomcat.threads.max", Integer.class)).isEqualTo(20);
        assertThat(defaultEnv.getProperty("server.tomcat.threads.min-spare", Integer.class)).isEqualTo(4);
        assertThat(defaultEnv.getProperty("server.tomcat.max-connections", Integer.class)).isEqualTo(100);
        assertThat(defaultEnv.getProperty("server.tomcat.accept-count", Integer.class)).isEqualTo(50);
        assertThat(defaultEnv.getProperty("server.tomcat.connection-timeout")).isEqualTo("15s");
        assertThat(defaultEnv.getProperty("server.tomcat.keep-alive-timeout")).isEqualTo("30s");
        assertThat(defaultEnv.getProperty("spring.task.execution.pool.core-size", Integer.class)).isEqualTo(2);
        assertThat(defaultEnv.getProperty("spring.task.execution.pool.max-size", Integer.class)).isEqualTo(4);
        assertThat(defaultEnv.getProperty("spring.task.execution.pool.queue-capacity", Integer.class)).isEqualTo(50);
        assertThat(defaultEnv.getProperty("app.cache.user-session.max-size")).isEqualTo("2000");
    }

    @Test
    @DisplayName("FR-003 / SC-003 / D-03 / Edge Case 2: variables de entorno deben sobreescribir Tomcat, @Async, HikariCP (relaxed binding) y UserSessionCache")
    void environmentVariablesShouldOverrideTomcatAsyncHikariAndSessionCache() throws IOException {
        Map<String, Object> tier2Env = Map.ofEntries(
                Map.entry("SERVER_TOMCAT_THREADS_MAX", "60"),
                Map.entry("SERVER_TOMCAT_THREADS_MIN_SPARE", "10"),
                Map.entry("SERVER_TOMCAT_MAX_CONNECTIONS", "400"),
                Map.entry("SERVER_TOMCAT_ACCEPT_COUNT", "100"),
                Map.entry("SERVER_TOMCAT_CONNECTION_TIMEOUT", "20s"),
                Map.entry("SERVER_TOMCAT_KEEP_ALIVE_TIMEOUT", "45s"),
                Map.entry("SPRING_TASK_EXECUTION_POOL_CORE_SIZE", "4"),
                Map.entry("SPRING_TASK_EXECUTION_POOL_MAX_SIZE", "8"),
                Map.entry("SPRING_TASK_EXECUTION_POOL_QUEUE_CAPACITY", "200"),
                Map.entry("SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE", "15"),
                Map.entry("SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE", "10"),
                Map.entry("SPRING_DATASOURCE_HIKARI_CONNECTION_TIMEOUT", "45000"),
                Map.entry("SPRING_DATASOURCE_HIKARI_VALIDATION_TIMEOUT", "8000"),
                Map.entry("APP_CACHE_USER_SESSION_MAX_SIZE", "10000")
        );

        StandardEnvironment env = loadEnvironmentWithEnvOverrides(tier2Env);
        Binder binder = Binder.get(env);

        assertThat(binder.bind("server.tomcat.threads.max", Integer.class).get()).isEqualTo(60);
        assertThat(binder.bind("server.tomcat.threads.min-spare", Integer.class).get()).isEqualTo(10);
        assertThat(binder.bind("server.tomcat.max-connections", Integer.class).get()).isEqualTo(400);
        assertThat(binder.bind("server.tomcat.accept-count", Integer.class).get()).isEqualTo(100);
        assertThat(binder.bind("server.tomcat.connection-timeout", String.class).get()).isEqualTo("20s");
        assertThat(binder.bind("server.tomcat.keep-alive-timeout", String.class).get()).isEqualTo("45s");

        assertThat(binder.bind("spring.task.execution.pool.core-size", Integer.class).get()).isEqualTo(4);
        assertThat(binder.bind("spring.task.execution.pool.max-size", Integer.class).get()).isEqualTo(8);
        assertThat(binder.bind("spring.task.execution.pool.queue-capacity", Integer.class).get()).isEqualTo(200);

        assertThat(binder.bind("spring.datasource.hikari.maximum-pool-size", Integer.class).get()).isEqualTo(15);
        assertThat(binder.bind("spring.datasource.hikari.minimum-idle", Integer.class).get()).isEqualTo(10);
        assertThat(binder.bind("spring.datasource.hikari.connection-timeout", Integer.class).get()).isEqualTo(45000);
        assertThat(binder.bind("spring.datasource.hikari.validation-timeout", Integer.class).get()).isEqualTo(8000);

        assertThat(binder.bind("app.cache.user-session.max-size", String.class).get()).isEqualTo("10000");

        StandardEnvironment blankSessionEnv = loadEnvironmentWithEnvOverrides(
                Map.of("APP_CACHE_USER_SESSION_MAX_SIZE", ""));
        String rawBlankSessionSize = blankSessionEnv.getProperty("app.cache.user-session.max-size");
        assertThat(rawBlankSessionSize).isEmpty();
    }

    @Test
    @DisplayName("FR-005 / FR-008 / D-05: application.yml debe configurar graceful shutdown, drenaje @Async y probes sin abrir métricas")
    void lifecycleProbesAndGracefulShutdownShouldBeConfiguredAndOverridable() throws IOException {
        Map<String, Object> server = getSection(applicationYaml, "server");
        assertThat(server.get("shutdown")).hasToString("graceful");

        Map<String, Object> spring = getSection(applicationYaml, "spring");
        Map<String, Object> lifecycle = getSection(spring, "lifecycle");
        assertThat(lifecycle.get("timeout-per-shutdown-phase")).hasToString("${SERVER_SHUTDOWN_TIMEOUT:20s}");

        Map<String, Object> task = getSection(spring, "task");
        Map<String, Object> execution = getSection(task, "execution");
        Map<String, Object> shutdown = getSection(execution, "shutdown");
        assertThat(shutdown.get("await-termination")).isEqualTo(Boolean.TRUE);
        assertThat(shutdown.get("await-termination-period"))
                .hasToString("${SPRING_TASK_EXECUTION_SHUTDOWN_AWAIT_TERMINATION_PERIOD:15s}");

        Map<String, Object> management = getSection(applicationYaml, "management");
        Map<String, Object> endpoints = getSection(management, "endpoints");
        Map<String, Object> web = getSection(endpoints, "web");
        Map<String, Object> exposure = getSection(web, "exposure");
        assertThat(exposure.get("include")).hasToString("health");

        Map<String, Object> endpoint = getSection(management, "endpoint");
        Map<String, Object> health = getSection(endpoint, "health");
        assertThat(health.get("show-details")).hasToString("when-authorized");

        Map<String, Object> probes = getSection(health, "probes");
        assertThat(probes.get("enabled")).isEqualTo(Boolean.TRUE);

        StandardEnvironment defaultEnv = loadEnvironmentWithEnvOverrides(Map.of());
        assertThat(defaultEnv.getProperty("server.shutdown")).isEqualTo("graceful");
        assertThat(defaultEnv.getProperty("spring.lifecycle.timeout-per-shutdown-phase")).isEqualTo("20s");
        assertThat(defaultEnv.getProperty("spring.task.execution.shutdown.await-termination", Boolean.class)).isTrue();
        assertThat(defaultEnv.getProperty("spring.task.execution.shutdown.await-termination-period")).isEqualTo("15s");
        assertThat(defaultEnv.getProperty("management.endpoint.health.probes.enabled", Boolean.class)).isTrue();

        StandardEnvironment overrideEnv = loadEnvironmentWithEnvOverrides(Map.of(
                "SERVER_SHUTDOWN_TIMEOUT", "30s",
                "SPRING_TASK_EXECUTION_SHUTDOWN_AWAIT_TERMINATION_PERIOD", "25s"
        ));
        Binder binder = Binder.get(overrideEnv);
        assertThat(binder.bind("spring.lifecycle.timeout-per-shutdown-phase", String.class).get()).isEqualTo("30s");
        assertThat(binder.bind("spring.task.execution.shutdown.await-termination-period", String.class).get())
                .isEqualTo("25s");
    }

    @Test
    @DisplayName("FR-007 / SC-005 / D-07: EasyEatApplication debe excluir UserDetailsServiceAutoConfiguration para evitar InMemoryUserDetailsManager y passwords temporales")
    void easyEatApplicationShouldExcludeUserDetailsServiceAutoConfiguration() {
        SpringBootApplication annotation = EasyEatApplication.class.getAnnotation(SpringBootApplication.class);
        assertThat(annotation).isNotNull();
        assertThat(annotation.exclude())
                .as("UserDetailsServiceAutoConfiguration debe estar excluida para suprimir contraseñas temporales en logs")
                .contains(UserDetailsServiceAutoConfiguration.class);
    }

    @Test
    @DisplayName("FR-007 / D-07: application.yml debe desactivar JMX, spring.application.admin, show-sql y format_sql, preservando format_sql=true en dev y local")
    void productionHygienePropertiesShouldBeDisabledInProdAndPreservedInDevAndLocal() throws IOException {
        Map<String, Object> spring = getSection(applicationYaml, "spring");
        Map<String, Object> jmx = getSection(spring, "jmx");
        assertThat(jmx.get("enabled")).isEqualTo(Boolean.FALSE);

        Map<String, Object> application = getSection(spring, "application");
        Map<String, Object> admin = getSection(application, "admin");
        assertThat(admin.get("enabled")).isEqualTo(Boolean.FALSE);

        Map<String, Object> jpa = getSection(spring, "jpa");
        assertThat(jpa.get("show-sql")).isEqualTo(Boolean.FALSE);
        Map<String, Object> jpaProps = getSection(jpa, "properties");
        Map<String, Object> hibernate = getSection(jpaProps, "hibernate");
        assertThat(hibernate.get("format_sql")).isEqualTo(Boolean.FALSE);

        Map<String, Object> devYaml = loadYamlFile("/application-dev.yml");
        Map<String, Object> devJpa = getSection(getSection(devYaml, "spring"), "jpa");
        assertThat(getSection(getSection(devJpa, "properties"), "hibernate").get("format_sql"))
                .isEqualTo(Boolean.TRUE);

        Map<String, Object> localYaml = loadYamlFile("/application-local.yml");
        Map<String, Object> localJpa = getSection(getSection(localYaml, "spring"), "jpa");
        assertThat(getSection(getSection(localJpa, "properties"), "hibernate").get("format_sql"))
                .isEqualTo(Boolean.TRUE);
    }

    @Test
    @DisplayName("FR-006 / D-06 / Edge Case 2: application.yml debe parametrizar topes de rate-limiting y password-reset con default 10000 y override por env")
    void rateLimitingAndPasswordResetMaxEntriesShouldBeConfigurableWithSafeDefaults() throws IOException {
        Map<String, Object> app = getSection(applicationYaml, "app");
        Map<String, Object> security = getSection(app, "security");
        Map<String, Object> rateLimiting = getSection(security, "rate-limiting");
        Map<String, Object> login = getSection(rateLimiting, "login");
        assertThat(login.get("max-email-entries")).hasToString("${APP_SECURITY_RATE_LIMITING_LOGIN_MAX_EMAIL_ENTRIES:10000}");
        assertThat(login.get("max-ip-entries")).hasToString("${APP_SECURITY_RATE_LIMITING_LOGIN_MAX_IP_ENTRIES:10000}");

        Map<String, Object> passwordReset = getSection(security, "password-reset");
        assertThat(passwordReset.get("cooldown-max-entries")).hasToString("${APP_SECURITY_PASSWORD_RESET_COOLDOWN_MAX_ENTRIES:10000}");

        StandardEnvironment defaultEnv = loadEnvironmentWithEnvOverrides(Map.of());
        assertThat(defaultEnv.getProperty("app.security.rate-limiting.login.max-email-entries")).isEqualTo("10000");
        assertThat(defaultEnv.getProperty("app.security.rate-limiting.login.max-ip-entries")).isEqualTo("10000");
        assertThat(defaultEnv.getProperty("app.security.password-reset.cooldown-max-entries")).isEqualTo("10000");

        StandardEnvironment overrideEnv = loadEnvironmentWithEnvOverrides(Map.of(
                "APP_SECURITY_RATE_LIMITING_LOGIN_MAX_EMAIL_ENTRIES", "25000",
                "APP_SECURITY_RATE_LIMITING_LOGIN_MAX_IP_ENTRIES", "30000",
                "APP_SECURITY_PASSWORD_RESET_COOLDOWN_MAX_ENTRIES", "15000"
        ));
        Binder binder = Binder.get(overrideEnv);
        assertThat(binder.bind("app.security.rate-limiting.login.max-email-entries", String.class).get()).isEqualTo("25000");
        assertThat(binder.bind("app.security.rate-limiting.login.max-ip-entries", String.class).get()).isEqualTo("30000");
        assertThat(binder.bind("app.security.password-reset.cooldown-max-entries", String.class).get()).isEqualTo("15000");

        StandardEnvironment blankEnv = loadEnvironmentWithEnvOverrides(Map.of(
                "APP_SECURITY_RATE_LIMITING_LOGIN_MAX_EMAIL_ENTRIES", "",
                "APP_SECURITY_RATE_LIMITING_LOGIN_MAX_IP_ENTRIES", "",
                "APP_SECURITY_PASSWORD_RESET_COOLDOWN_MAX_ENTRIES", ""
        ));
        assertThat(blankEnv.getProperty("app.security.rate-limiting.login.max-email-entries")).isEmpty();
        assertThat(blankEnv.getProperty("app.security.rate-limiting.login.max-ip-entries")).isEmpty();
        assertThat(blankEnv.getProperty("app.security.password-reset.cooldown-max-entries")).isEmpty();
    }

    private static Map<String, Object> loadYamlFile(String resourcePath) throws IOException {
        Yaml yaml = new Yaml();
        try (InputStream in = BackendResourceGovernanceConfigurationTest.class.getResourceAsStream(resourcePath)) {
            assertThat(in).as("%s debe existir en el classpath", resourcePath).isNotNull();
            Map<String, Object> loaded = yaml.load(in);
            assertThat(loaded).isNotNull();
            return loaded;
        }
    }

    private static StandardEnvironment loadEnvironmentWithEnvOverrides(Map<String, Object> envOverrides) throws IOException {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().addFirst(
                new SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, envOverrides));

        YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
        List<PropertySource<?>> yamlSources = loader.load("application", new ClassPathResource("application.yml"));
        for (PropertySource<?> source : yamlSources) {
            environment.getPropertySources().addLast(source);
        }
        return environment;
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
