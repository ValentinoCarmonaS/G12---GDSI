package com.easyeat.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Contrato estático y estructural de Dockerfile Backend (Specs 017 / 029)")
class BackendDockerfileContractTest {

    private final File dockerfile = new File("Dockerfile");

    @Test
    @DisplayName("Debe existir el archivo Dockerfile en el directorio raíz del backend")
    void dockerfileExists() {
        assertThat(dockerfile)
                .withFailMessage("El archivo Dockerfile debe existir en easyeat/backend/Dockerfile")
                .exists()
                .isFile();
    }

    @Test
    @DisplayName("Dockerfile debe definir etapa de build con maven:3.9.9-eclipse-temurin-21-alpine")
    void dockerfileBuildStage() throws IOException {
        assertThat(dockerfile).exists();
        List<String> lines = Files.readAllLines(dockerfile.toPath());

        boolean hasBuildStage = lines.stream().anyMatch(line ->
                line.matches("(?i)^FROM\\s+maven:3\\.9\\.9-eclipse-temurin-21-alpine.*"));
        assertThat(hasBuildStage)
                .withFailMessage("Dockerfile debe usar maven:3.9.9-eclipse-temurin-21-alpine en la etapa de compilación")
                .isTrue();

        boolean hasPackageCommand = lines.stream().anyMatch(line ->
                line.contains("mvn") && line.contains("package") && line.contains("-DskipTests"));
        assertThat(hasPackageCommand)
                .withFailMessage("Dockerfile debe compilar con mvn package omitiendo tests (-DskipTests)")
                .isTrue();

        boolean extractsWithJarModeTools = lines.stream().anyMatch(line ->
                line.contains("-Djarmode=tools") && line.contains("extract"));
        assertThat(extractsWithJarModeTools)
                .withFailMessage("Dockerfile debe extraer el artefacto en fase de build con -Djarmode=tools ... extract (FR-004, D-04)")
                .isTrue();
    }

    @Test
    @DisplayName("Dockerfile debe definir etapa de runtime con JRE Alpine, usuario easyeat y flags JVM de memoria")
    void dockerfileRuntimeStage() throws IOException {
        assertThat(dockerfile).exists();
        List<String> lines = Files.readAllLines(dockerfile.toPath());

        boolean hasRuntimeStage = lines.stream().anyMatch(line ->
                line.matches("(?i)^FROM\\s+eclipse-temurin:21-jre-alpine.*"));
        assertThat(hasRuntimeStage)
                .withFailMessage("Dockerfile debe usar eclipse-temurin:21-jre-alpine en la etapa de runtime")
                .isTrue();

        boolean createsUser = lines.stream().anyMatch(line ->
                line.contains("adduser") && line.contains("easyeat"));
        assertThat(createsUser)
                .withFailMessage("Dockerfile debe crear un usuario no privilegiado 'easyeat'")
                .isTrue();

        boolean switchesUser = lines.stream().anyMatch(line ->
                line.matches("(?i)^USER\\s+easyeat"));
        assertThat(switchesUser)
                .withFailMessage("Dockerfile debe conmutar la identidad de ejecución a 'USER easyeat'")
                .isTrue();

        boolean copiesLibDirectory = lines.stream().anyMatch(line ->
                line.contains("COPY") && line.contains("/app/lib/"));
        assertThat(copiesLibDirectory)
                .withFailMessage("Dockerfile debe copiar por separado las dependencias extraídas a /app/lib/ (FR-004, D-04)")
                .isTrue();

        boolean copiesJar = lines.stream().anyMatch(line ->
                line.contains("COPY") && line.contains("/app/app.jar"));
        assertThat(copiesJar)
                .withFailMessage("Dockerfile debe copiar el artefacto empaquetado como /app/app.jar")
                .isTrue();

        String content = String.join("\n", lines);

        assertThat(content)
                .withFailMessage("Dockerfile NO debe contener el techo obsoleto -XX:MaxRAMPercentage=75.0 (enmienda Spec 029)")
                .doesNotContain("-XX:MaxRAMPercentage=75.0");

        assertThat(content)
                .withFailMessage("Dockerfile debe declarar -XX:+UseContainerSupport y -XX:+ExitOnOutOfMemoryError")
                .contains("-XX:+UseContainerSupport")
                .contains("-XX:+ExitOnOutOfMemoryError");

        assertThat(content)
                .withFailMessage("Dockerfile debe usar ENTRYPOINT [\"sh\", \"-c\", \"... exec java ...\"] para propagar SIGTERM a PID 1")
                .contains("ENTRYPOINT [\"sh\", \"-c\"")
                .contains("exec java");

        assertThat(content)
                .withFailMessage("Dockerfile debe sanitizar (unset) variables vacías de Spring/aplicación antes de exec java")
                .contains("unset");

        assertThat(content)
                .withFailMessage("Dockerfile debe entrenar el archivo AppCDS /app/application.jsa sin conexión JDBC real y asignar propiedad a easyeat:easyeat (FR-004, T028)")
                .contains("-XX:ArchiveClassesAtExit=/app/application.jsa")
                .contains("-Dspring.context.exit=onRefresh")
                .contains("--spring.flyway.enabled=false")
                .contains("--spring.jpa.hibernate.ddl-auto=none")
                .contains("--spring.datasource.hikari.initialization-fail-timeout=-1")
                .contains("chown -R easyeat:easyeat /app");

        assertThat(content)
                .withFailMessage("Dockerfile debe exponer el puerto 8080 según Contrato 02")
                .contains("EXPOSE 8080");

        assertThat(content)
                .withFailMessage("Dockerfile debe cargar AppCDS con -Xshare:auto (nunca -Xshare:on) para degradación limpia ante overrides Tier 2/3 (FR-004, T028)")
                .contains("${JVM_CDS_OPTS:--Xshare:auto -XX:SharedArchiveFile=/app/application.jsa}")
                .doesNotContain("-Xshare:on");

        assertThat(content)
                .withFailMessage("Dockerfile debe parametrizar las opciones JVM con expansión POSIX ${VAR:-default} resiliente a variables vacías")
                .contains("-Xms${JVM_MIN_HEAP:-64m}")
                .contains("-Xmx${JVM_MAX_HEAP:-176m}")
                .contains("-XX:MaxMetaspaceSize=${JVM_MAX_METASPACE:-112m}")
                .contains("-XX:ReservedCodeCacheSize=${JVM_CODE_CACHE:-32m}")
                .contains("-XX:MaxDirectMemorySize=${JVM_DIRECT_MEMORY:-32m}")
                .contains("-Xss${JVM_THREAD_STACK:-256k}")
                .contains("${JVM_GC_OPTS:--XX:+UseSerialGC}")
                .contains("${JVM_HEAP_FREE_OPTS:--XX:MinHeapFreeRatio=20 -XX:MaxHeapFreeRatio=40}")
                .contains("-XX:TieredStopAtLevel=${JVM_TIERED_STOP_AT_LEVEL:-1}")
                .contains("${JVM_EXTRA_OPTS:-}");
    }
}

