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
                .withFailMessage("Dockerfile debe definir el perfil por defecto de 512 MB con SerialGC y compactación de heap")
                .contains("-XX:+UseSerialGC")
                .contains("-XX:MinHeapFreeRatio=20")
                .contains("-XX:MaxHeapFreeRatio=40");

        assertThat(content)
                .withFailMessage("Dockerfile debe acotar Xms=64m, Xmx=176m, MaxMetaspaceSize=112m, ReservedCodeCacheSize=32m, MaxDirectMemorySize=32m, Xss=256k y TieredStopAtLevel=1")
                .containsPattern("-Xms(\\Q${JVM_MIN_HEAP:-\\E)?64m")
                .containsPattern("-Xmx(\\Q${JVM_MAX_HEAP:-\\E)?176m")
                .containsPattern("-XX:MaxMetaspaceSize=(\\Q${JVM_MAX_METASPACE:-\\E)?112m")
                .containsPattern("-XX:ReservedCodeCacheSize=(\\Q${JVM_CODE_CACHE:-\\E)?32m")
                .containsPattern("-XX:MaxDirectMemorySize=(\\Q${JVM_DIRECT_MEMORY:-\\E)?32m")
                .containsPattern("-Xss(\\Q${JVM_THREAD_STACK:-\\E)?256k")
                .containsPattern("-XX:TieredStopAtLevel=(\\Q${JVM_TIERED_STOP_AT_LEVEL:-\\E)?1");
    }
}

