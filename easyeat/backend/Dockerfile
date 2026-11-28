# ==============================================================================
# Etapa 1: Build y empaquetado del artefacto Spring Boot con Maven y JDK 21
# ==============================================================================
FROM maven:3.9.9-eclipse-temurin-21-alpine AS builder

WORKDIR /workspace

# Copiar configuración de dependencias y código fuente
COPY pom.xml .
COPY src ./src

# Compilar y empaquetar el JAR ejecutable omitiendo tests y cobertura
RUN mvn clean package -DskipTests -Djacoco.skip=true

# ==============================================================================
# Etapa 2: Runtime liviano JRE 21 Alpine con usuario sin privilegios y memoria gobernada
# ==============================================================================
FROM eclipse-temurin:21-jre-alpine

WORKDIR /app

# Crear grupo y usuario no privilegiado 'easyeat' para aislar la ejecución
RUN addgroup -S easyeat && adduser -S easyeat -G easyeat

# Copiar exclusivamente el JAR generado desde la etapa de compilación
COPY --from=builder /workspace/target/*.jar /app/app.jar

# Transferir la propiedad de los archivos al usuario 'easyeat'
RUN chown -R easyeat:easyeat /app

# Conmutar la identidad de ejecución a usuario no-root
USER easyeat

# Exponer el puerto por defecto documentado
EXPOSE 8080

# Gobernanza integral de memoria JVM por defecto para entornos de 512 MB (Spec 029)
ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:+ExitOnOutOfMemoryError", "-XX:+UseSerialGC", "-Xms64m", "-Xmx176m", "-XX:MaxMetaspaceSize=112m", "-XX:ReservedCodeCacheSize=32m", "-XX:MaxDirectMemorySize=32m", "-Xss256k", "-XX:TieredStopAtLevel=1", "-XX:MinHeapFreeRatio=20", "-XX:MaxHeapFreeRatio=40", "-jar", "/app/app.jar"]

